package dev.localdiary.app.data.repo

import androidx.room.withTransaction
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.dao.TimelineItem
import dev.localdiary.app.data.db.entity.DocumentEntity
import dev.localdiary.app.data.db.entity.DocumentImageEntity
import dev.localdiary.app.data.db.entity.DocumentTagEntity
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.DraftRules
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.Draft
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.DraftDiscardResult
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.DraftSummary
import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.EntryValidationResult
import dev.localdiary.app.domain.model.OpenDraftResult
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Repository backed by Room. Formal reads keep their T04 queries while T05
 * introduces a draft-first write path guarded by [WriteGate] and transactions.
 */
class RoomDiaryRepository(
    database: DiaryDb,
    private val clockProvider: ClockProvider,
    private val writeGate: WriteGate = WriteGate(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : DiaryRepository {
    private val db = database
    private val documents = database.documentDao()
    private val tagDao = database.documentTagDao()
    private val imageDao = database.documentImageDao()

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
            writeGate.withLock {
                db.withTransaction { documents.insert(entity) }
            }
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
            writeGate.withLock {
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
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveEntryResult.Failure(e)
        }
    }

    override suspend fun openDraft(entryId: String?, date: LocalDate): OpenDraftResult {
        return try {
            writeGate.withLock {
                db.withTransaction {
                    if (entryId != null) {
                        val entry = documents.getById(entryId)
                        if (entry == null ||
                            entry.kind != KIND_ENTRY ||
                            entry.deletedMs != null ||
                            entry.draftOf != null
                        ) {
                            return@withTransaction OpenDraftResult.NotFound
                        }
                        val existingDraft = documents.getDraftForEntry(entryId)
                        if (existingDraft != null) {
                            val draft = existingDraft.toDraft()
                                ?: return@withTransaction OpenDraftResult.Failure(
                                    IllegalStateException("invalid draft row"),
                                )
                            OpenDraftResult.Ready(
                                draft = draft,
                                restored = true,
                                staleBase = entry.revision != existingDraft.baseRevision,
                                currentUpdatedMs = entry.updatedMs,
                            )
                        } else {
                            val newId = "draft-${idGenerator()}"
                            val now = clockProvider.now().toEpochMilli()
                            val entity = DocumentEntity(
                                id = newId,
                                kind = KIND_DRAFT,
                                diaryDate = entry.diaryDate,
                                minute = entry.minute,
                                zoneId = entry.zoneId,
                                title = entry.title,
                                body = entry.body,
                                mood = entry.mood,
                                place = entry.place,
                                favorite = false,
                                createdMs = now,
                                updatedMs = now,
                                revision = 1,
                                deletedMs = null,
                                draftOf = entry.id,
                                baseRevision = entry.revision,
                                bookId = null,
                                ordinal = null,
                                sourceId = null,
                            )
                            documents.insert(entity)
                            copyChildren(from = entry.id, to = newId)
                            OpenDraftResult.Ready(
                                draft = entity.toDraft()!!,
                                restored = false,
                                staleBase = false,
                                currentUpdatedMs = entry.updatedMs,
                            )
                        }
                    } else {
                        val newId = "draft-${idGenerator()}"
                        val now = clockProvider.now().toEpochMilli()
                        val entity = DocumentEntity(
                            id = newId,
                            kind = KIND_DRAFT,
                            diaryDate = DiaryDates.formatDate(date),
                            minute = DiaryDates.defaultMinute(clockProvider),
                            zoneId = clockProvider.zone().id,
                            title = "",
                            body = "",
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
                        documents.insert(entity)
                        OpenDraftResult.Ready(
                            draft = entity.toDraft()!!,
                            restored = false,
                            staleBase = false,
                            currentUpdatedMs = null,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OpenDraftResult.Failure(e)
        }
    }

    override suspend fun openDraftById(draftId: String): OpenDraftResult {
        return try {
            db.withTransaction {
                val entity = documents.getById(draftId)
                if (entity == null || entity.kind != KIND_DRAFT || entity.deletedMs != null) {
                    return@withTransaction OpenDraftResult.NotFound
                }
                val draft = entity.toDraft()
                    ?: return@withTransaction OpenDraftResult.NotFound
                val original = entity.draftOf?.let { id ->
                    documents.getById(id)?.takeIf {
                        it.kind == KIND_ENTRY && it.deletedMs == null && it.draftOf == null
                    }
                }
                val stale = entity.draftOf != null &&
                    (original == null || original.revision != entity.baseRevision)
                OpenDraftResult.Ready(
                    draft = draft,
                    restored = true,
                    staleBase = stale,
                    currentUpdatedMs = original?.updatedMs,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OpenDraftResult.Failure(e)
        }
    }

    override suspend fun drafts(): List<DraftSummary> =
        documents.drafts().mapNotNull { row ->
            val date = DiaryDates.parseDate(row.diaryDate) ?: return@mapNotNull null
            DraftSummary(
                id = row.id,
                draftOf = row.draftOf,
                diaryDate = date,
                minute = row.minute,
                title = row.title,
                preview = EntryRules.previewText(row.preview),
                updatedMs = row.updatedMs,
            )
        }

    override suspend fun flushDraft(
        draftId: String,
        expectedRevision: Long,
        snapshot: DraftSnapshot,
    ): DraftSaveResult {
        val normalized = DraftRules.normalize(snapshot)
        DraftRules.validationError(normalized)?.let { return DraftSaveResult.Invalid(it) }
        return try {
            writeGate.withLock {
                db.withTransaction {
                    val now = clockProvider.now().toEpochMilli()
                    val existing = documents.getById(draftId)
                    if (existing == null) {
                        if (expectedRevision != 0L) {
                            return@withTransaction DraftSaveResult.NotFound
                        }
                        val original = normalized.draftOf?.let { id ->
                            documents.getById(id)?.takeIf {
                                it.kind == KIND_ENTRY && it.deletedMs == null && it.draftOf == null
                            }
                        }
                        val forcedStale = normalized.draftOf != null && original == null
                        val entity = DocumentEntity(
                            id = draftId,
                            kind = KIND_DRAFT,
                            diaryDate = DiaryDates.formatDate(normalized.diaryDate),
                            minute = normalized.minute,
                            zoneId = normalized.zoneId,
                            title = normalized.title,
                            body = normalized.body,
                            mood = normalized.mood,
                            place = normalized.place,
                            favorite = false,
                            createdMs = now,
                            updatedMs = now,
                            revision = 1,
                            deletedMs = null,
                            draftOf = original?.id,
                            baseRevision = original?.revision,
                            bookId = null,
                            ordinal = null,
                            sourceId = null,
                        )
                        documents.insert(entity)
                        replaceChildren(draftId, normalized.tags, normalized.images)
                        DraftSaveResult.Success(
                            revision = 1,
                            updatedMs = now,
                            staleBase = forcedStale,
                            currentUpdatedMs = original?.updatedMs,
                        )
                    } else {
                        if (existing.kind != KIND_DRAFT || existing.deletedMs != null) {
                            return@withTransaction DraftSaveResult.NotFound
                        }
                        if (existing.revision != expectedRevision) {
                            return@withTransaction DraftSaveResult.StaleRevision
                        }
                        val rows = documents.updateDraft(
                            id = draftId,
                            date = DiaryDates.formatDate(normalized.diaryDate),
                            minute = normalized.minute,
                            zone = normalized.zoneId,
                            title = normalized.title,
                            body = normalized.body,
                            mood = normalized.mood,
                            place = normalized.place,
                            now = now,
                            rev = expectedRevision,
                        )
                        if (rows != 1) {
                            val stillThere = documents.getById(draftId)
                            return@withTransaction if (stillThere == null ||
                                stillThere.kind != KIND_DRAFT ||
                                stillThere.deletedMs != null
                            ) {
                                DraftSaveResult.NotFound
                            } else {
                                DraftSaveResult.StaleRevision
                            }
                        }
                        replaceChildren(draftId, normalized.tags, normalized.images)
                        val saved = documents.getById(draftId)
                            ?: return@withTransaction DraftSaveResult.NotFound
                        val original = saved.draftOf?.let { id ->
                            documents.getById(id)?.takeIf {
                                it.kind == KIND_ENTRY && it.deletedMs == null && it.draftOf == null
                            }
                        }
                        val stale = saved.draftOf != null &&
                            (original == null || original.revision != saved.baseRevision)
                        DraftSaveResult.Success(
                            revision = saved.revision,
                            updatedMs = saved.updatedMs,
                            staleBase = stale,
                            currentUpdatedMs = original?.updatedMs,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftSaveResult.Failure(e)
        }
    }

    override suspend fun commitDraft(
        draftId: String,
        expectedRevision: Long,
    ): DraftCommitResult {
        return try {
            writeGate.withLock {
                db.withTransaction {
                    val draft = documents.getById(draftId)
                    if (draft == null || draft.kind != KIND_DRAFT || draft.deletedMs != null) {
                        return@withTransaction DraftCommitResult.NotFound
                    }
                    if (draft.revision != expectedRevision) {
                        return@withTransaction DraftCommitResult.StaleRevision
                    }
                    val date = DiaryDates.parseDate(draft.diaryDate)
                        ?: return@withTransaction DraftCommitResult.Invalid(
                            EntryValidationError.InvalidCharacters(EntryField.CONTENT),
                        )
                    val validation = EntryRules.validate(
                        title = draft.title,
                        body = draft.body,
                        diaryDate = date,
                        minute = draft.minute,
                        zoneId = draft.zoneId,
                    )
                    if (validation is EntryValidationResult.Invalid) {
                        return@withTransaction DraftCommitResult.Invalid(validation.error)
                    }
                    val valid = (validation as EntryValidationResult.Valid).draft
                    val now = clockProvider.now().toEpochMilli()
                    if (draft.draftOf == null) {
                        val rows = documents.commitDraftAsNew(draftId, now, expectedRevision)
                        if (rows != 1) {
                            DraftCommitResult.StaleRevision
                        } else {
                            DraftCommitResult.Success(draftId, draft.revision + 1)
                        }
                    } else {
                        val original = documents.getById(draft.draftOf)
                        if (original == null ||
                            original.kind != KIND_ENTRY ||
                            original.deletedMs != null ||
                            original.draftOf != null ||
                            draft.baseRevision == null ||
                            original.revision != draft.baseRevision
                        ) {
                            return@withTransaction DraftCommitResult.Conflict(
                                savedAtMs = draft.updatedMs,
                                currentUpdatedMs = original?.updatedMs,
                            )
                        }
                        val rows = documents.applyDraft(
                            id = original.id,
                            date = DiaryDates.formatDate(valid.diaryDate),
                            minute = valid.minute,
                            zone = valid.zoneId,
                            title = valid.title,
                            body = valid.body,
                            mood = draft.mood,
                            place = draft.place,
                            now = now,
                            rev = draft.baseRevision,
                        )
                        if (rows != 1) {
                            return@withTransaction DraftCommitResult.Conflict(
                                savedAtMs = draft.updatedMs,
                                currentUpdatedMs = original.updatedMs,
                            )
                        }
                        replaceEntryChildrenFromDraft(original.id, draftId)
                        val deleted = documents.deleteDraft(draftId, expectedRevision)
                        if (deleted != 1) {
                            throw IllegalStateException("draft changed during commit")
                        }
                        DraftCommitResult.Success(original.id, original.revision + 1)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftCommitResult.Failure(e)
        }
    }

    override suspend fun saveDraftAsNew(
        draftId: String,
        expectedRevision: Long,
    ): DraftCommitResult {
        return try {
            writeGate.withLock {
                db.withTransaction {
                    val draft = documents.getById(draftId)
                    if (draft == null || draft.kind != KIND_DRAFT || draft.deletedMs != null) {
                        return@withTransaction DraftCommitResult.NotFound
                    }
                    if (draft.revision != expectedRevision) {
                        return@withTransaction DraftCommitResult.StaleRevision
                    }
                    val date = DiaryDates.parseDate(draft.diaryDate)
                        ?: return@withTransaction DraftCommitResult.Invalid(
                            EntryValidationError.InvalidCharacters(EntryField.CONTENT),
                        )
                    val validation = EntryRules.validate(
                        title = draft.title,
                        body = draft.body,
                        diaryDate = date,
                        minute = draft.minute,
                        zoneId = draft.zoneId,
                    )
                    if (validation is EntryValidationResult.Invalid) {
                        return@withTransaction DraftCommitResult.Invalid(validation.error)
                    }
                    val now = clockProvider.now().toEpochMilli()
                    val rows = documents.commitDraftAsNew(draftId, now, expectedRevision)
                    if (rows != 1) {
                        DraftCommitResult.StaleRevision
                    } else {
                        DraftCommitResult.Success(draftId, draft.revision + 1)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftCommitResult.Failure(e)
        }
    }

    override suspend fun discardDraft(
        draftId: String,
        expectedRevision: Long,
    ): DraftDiscardResult {
        return try {
            writeGate.withLock {
                db.withTransaction {
                    val draft = documents.getById(draftId)
                    if (draft == null) {
                        return@withTransaction DraftDiscardResult.Success
                    }
                    if (draft.kind != KIND_DRAFT) {
                        return@withTransaction DraftDiscardResult.Success
                    }
                    if (draft.revision != expectedRevision) {
                        return@withTransaction DraftDiscardResult.StaleRevision
                    }
                    documents.deleteDraft(draftId, expectedRevision)
                    DraftDiscardResult.Success
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftDiscardResult.Failure(e)
        }
    }

    private suspend fun copyChildren(from: String, to: String) {
        val entryTags = tagDao.tagsOf(from)
        if (entryTags.isNotEmpty()) {
            tagDao.insertAll(entryTags.map { DocumentTagEntity(to, it) })
        }
        val entryImages = imageDao.imagesOf(from)
        if (entryImages.isNotEmpty()) {
            imageDao.insertAll(entryImages.map { DocumentImageEntity(to, it.position, it.sha256) })
        }
    }

    private suspend fun replaceChildren(
        documentId: String,
        tagList: List<String>,
        imageHashes: List<String>,
    ) {
        tagDao.deleteTags(documentId)
        val distinctTags = tagList.distinct()
        if (distinctTags.isNotEmpty()) {
            tagDao.insertAll(distinctTags.map { DocumentTagEntity(documentId, it) })
        }
        imageDao.deleteImages(documentId)
        if (imageHashes.isNotEmpty()) {
            imageDao.insertAll(
                imageHashes.mapIndexed { position, sha ->
                    DocumentImageEntity(documentId, position, sha)
                },
            )
        }
    }

    private suspend fun replaceEntryChildrenFromDraft(entryId: String, draftId: String) {
        val draftTags = tagDao.tagsOf(draftId)
        tagDao.deleteTags(entryId)
        if (draftTags.isNotEmpty()) {
            tagDao.insertAll(draftTags.map { DocumentTagEntity(entryId, it) })
        }
        val draftImages = imageDao.imagesOf(draftId)
        imageDao.deleteImages(entryId)
        if (draftImages.isNotEmpty()) {
            imageDao.insertAll(
                draftImages.mapIndexed { position, image ->
                    DocumentImageEntity(entryId, position, image.sha256)
                },
            )
        }
    }

    private suspend fun DocumentEntity.toDraft(): Draft? {
        if (kind != KIND_DRAFT || deletedMs != null) return null
        val date = DiaryDates.parseDate(diaryDate) ?: return null
        return Draft(
            id = id,
            draftOf = draftOf,
            baseRevision = baseRevision,
            diaryDate = date,
            minute = minute,
            zoneId = zoneId,
            title = title,
            body = body,
            mood = mood,
            place = place,
            createdMs = createdMs,
            updatedMs = updatedMs,
            revision = revision,
            tags = tagDao.tagsOf(id),
            images = imageDao.imagesOf(id).map { it.sha256 },
        )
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
        const val KIND_DRAFT = "DRAFT"
    }
}
