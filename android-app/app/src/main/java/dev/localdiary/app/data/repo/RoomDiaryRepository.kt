package dev.localdiary.app.data.repo

import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.dao.TimelineItem
import dev.localdiary.app.data.db.entity.DocumentEntity
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.EntryValidationResult
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * T04 repository for formal entries. It deliberately has no draft/autosave
 * behavior yet; T05 replaces the editor write path with draft-first commits.
 */
class RoomDiaryRepository(
    database: DiaryDb,
    private val clockProvider: ClockProvider,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : DiaryRepository {
    private val documents = database.documentDao()

    override suspend fun timeline(cursor: TimelineCursor?): List<EntrySummary> =
        documents.timeline(
            beforeDate = cursor?.let { DiaryDates.formatDate(it.diaryDate) },
            beforeMinute = cursor?.minute,
            beforeId = cursor?.id,
        ).map { it.toSummary() }

    override suspend fun getEntry(id: String): Entry? {
        val entity = documents.getById(id) ?: return null
        if (entity.kind != KIND_ENTRY || entity.deletedMs != null || entity.draftOf != null) {
            return null
        }
        val date = DiaryDates.parseDate(entity.diaryDate) ?: return null
        return Entry(
            id = entity.id,
            diaryDate = date,
            minute = entity.minute,
            zoneId = entity.zoneId,
            title = entity.title,
            body = entity.body,
            mood = entity.mood,
            place = entity.place,
            favorite = entity.favorite,
            createdMs = entity.createdMs,
            updatedMs = entity.updatedMs,
            revision = entity.revision,
        )
    }

    override suspend fun createEntry(draft: EntryDraftInput): SaveEntryResult {
        val validated = when (val result = validate(draft)) {
            is EntryValidationResult.Valid -> result.draft
            is EntryValidationResult.Invalid -> return SaveEntryResult.Invalid(result.error)
        }
        val now = clockProvider.now().toEpochMilli()
        val id = idGenerator()
        val entity = DocumentEntity(
            id = id,
            kind = KIND_ENTRY,
            diaryDate = DiaryDates.formatDate(validated.diaryDate),
            minute = validated.minute,
            zoneId = validated.zoneId,
            title = validated.title,
            body = validated.body,
            mood = null,
            place = null,
            favorite = false,
            createdMs = now,
            updatedMs = now,
            revision = 1,
            deletedMs = null,
            draftOf = null,
            baseRevision = null,
            bookId = null,
            ordinal = null,
            sourceId = null,
        )
        return try {
            documents.insert(entity)
            SaveEntryResult.Success(entryId = id, revision = 1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveEntryResult.Failure(e)
        }
    }

    override suspend fun updateEntry(
        id: String,
        expectedRevision: Long,
        draft: EntryDraftInput,
    ): SaveEntryResult {
        val validated = when (val result = validate(draft)) {
            is EntryValidationResult.Valid -> result.draft
            is EntryValidationResult.Invalid -> return SaveEntryResult.Invalid(result.error)
        }
        val now = clockProvider.now().toEpochMilli()
        return try {
            val rows = documents.updateEntryContent(
                id = id,
                date = DiaryDates.formatDate(validated.diaryDate),
                minute = validated.minute,
                zone = validated.zoneId,
                title = validated.title,
                body = validated.body,
                now = now,
                rev = expectedRevision,
            )
            if (rows == 1) {
                SaveEntryResult.Success(entryId = id, revision = expectedRevision + 1)
            } else {
                val existing = documents.getById(id)
                if (existing == null ||
                    existing.kind != KIND_ENTRY ||
                    existing.deletedMs != null ||
                    existing.draftOf != null
                ) {
                    SaveEntryResult.NotFound
                } else {
                    SaveEntryResult.StaleRevision
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveEntryResult.Failure(e)
        }
    }

    private fun validate(draft: EntryDraftInput): EntryValidationResult =
        EntryRules.validate(
            title = draft.title,
            body = draft.body,
            diaryDate = draft.diaryDate,
            minute = draft.minute,
            zoneId = draft.zoneId,
        )

    private fun TimelineItem.toSummary(): EntrySummary = EntrySummary(
        id = id,
        diaryDate = DiaryDates.parseDate(diaryDate) ?: error("invalid diary_date in timeline"),
        minute = minute,
        title = title,
        preview = preview,
        mood = mood,
        favorite = favorite,
        thumb = thumb,
    )

    private companion object {
        const val KIND_ENTRY = "ENTRY"
    }
}
