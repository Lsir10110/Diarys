package dev.localdiary.app.data.repo

import androidx.room.withTransaction
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.files.digest
import dev.localdiary.app.data.files.ImageRejected
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.domain.model.ImageAttachResult
import dev.localdiary.app.domain.model.ImageIssue
import dev.localdiary.app.domain.model.ImageSource
import dev.localdiary.app.domain.model.ImageInsertion
import dev.localdiary.app.domain.model.ImagePlacement
import dev.localdiary.app.domain.model.withImage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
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
import dev.localdiary.app.domain.MetadataRules
import dev.localdiary.app.domain.model.Draft
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.DraftDiscardResult
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.DraftSummary
import dev.localdiary.app.domain.model.PurgePlan
import dev.localdiary.app.domain.model.TrashItem
import dev.localdiary.app.domain.model.TrashResult
import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.EntryValidationResult
import dev.localdiary.app.domain.model.OpenDraftResult
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor
import dev.localdiary.app.domain.model.EntryQuery
import dev.localdiary.app.domain.model.BookCandidate
import dev.localdiary.app.domain.model.BookChapterSummary
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookCursor
import dev.localdiary.app.domain.model.BookDetail
import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookPickPage
import dev.localdiary.app.domain.model.BookPickQuery
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookSummary
import dev.localdiary.app.domain.model.BookUpdateResult
import dev.localdiary.app.domain.model.BookValidationError
import dev.localdiary.app.domain.model.ProgressSaveResult
import dev.localdiary.app.domain.model.ReadingChapter
import dev.localdiary.app.domain.ReadingProgressRules
import dev.localdiary.app.data.db.entity.AnchorEntity
import dev.localdiary.app.data.db.entity.BookEntity
import dev.localdiary.app.data.db.dao.BookCandidateRow
import dev.localdiary.app.data.db.dao.BookChapterRow
import dev.localdiary.app.data.db.dao.BookSummaryRow
import dev.localdiary.app.domain.BookRules
import java.time.YearMonth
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
    private val store: AssetStore? = null,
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

    override suspend fun search(query: EntryQuery, skip: Int): List<EntrySummary> {
        val text = query.text.trim()
        require(skip >= 0 && MetadataRules.validLine(text, MetadataRules.MAX_QUERY))
        return documents.search(query.favorite, query.tag, query.mood, text, skip, query.place,
            query.day?.let(DiaryDates::formatDate)).map { it.toSummary() }
    }

    override suspend fun month(month: YearMonth): Map<LocalDate, Int> {
        require(month.year in 1..9999)
        val rows = if (month == YearMonth.from(DiaryDates.MAX_DATE)) documents.lastMonth()
        else documents.month(month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString())
        return rows.associate { LocalDate.parse(it.diaryDate) to it.total }
    }

    override suspend fun activeTags() = tagDao.activeTags()
    override suspend fun places() = documents.places()

    override suspend fun setFavorite(id: String, revision: Long, value: Boolean): Boolean =
        writeGate.withLock {
            db.withTransaction {
                if (documents.favorite(id, revision, value, clockProvider.now().toEpochMilli()) != 1) {
                    return@withTransaction false
                }
                documents.advanceDraftBase(id, revision)
                true
            }
        }

    override suspend fun trashed(limit: Int): List<TrashItem> {
        require(limit > 0)
        return documents.trashed(limit)
    }

    override suspend fun getEntry(id: String) = readEntry(id, deleted = false)

    override suspend fun trashedEntry(id: String) = readEntry(id, deleted = true)

    private suspend fun readEntry(id: String, deleted: Boolean): Entry? = db.withTransaction {
        val entity = documents.getById(id) ?: return@withTransaction null
        if (entity.kind != KIND_ENTRY || (entity.deletedMs != null) != deleted || entity.draftOf != null) {
            return@withTransaction null
        }
        val date = DiaryDates.parseDate(entity.diaryDate) ?: return@withTransaction null
        val photos = imageDao.imagesOf(id)
        Entry(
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
            tags = tagDao.tagsOf(id),
            images = photos.map { it.sha256 },
            placements = photos.map { ImagePlacement(it.offset16, it.caption) },
        )
    }

    private suspend fun changeTrash(action: suspend () -> TrashResult): TrashResult = try {
        writeGate.withLock(action)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        TrashResult.FAILED
    }

    override suspend fun trash(id: String, revision: Long) = changeTrash {
        db.withTransaction {
            val rows = documents.trash(id, revision, clockProvider.now().toEpochMilli())
            when {
                rows == 1 -> TrashResult.SUCCESS
                documents.getDraftForEntry(id) != null -> TrashResult.HAS_DRAFT
                else -> TrashResult.CHANGED
            }
        }
    }

    override suspend fun restore(id: String, revision: Long) = changeTrash {
        db.withTransaction {
            val rows = documents.restore(id, revision, clockProvider.now().toEpochMilli())
            if (rows == 1) TrashResult.SUCCESS else TrashResult.CHANGED
        }
    }

    private suspend fun currentPlan(sourceId: String?) = PurgePlan(
        sourceId, documents.trashVersions(sourceId), documents.retainedBooks(sourceId),
    )

    override suspend fun planPurge(sourceId: String?) = db.withTransaction { currentPlan(sourceId) }

    override suspend fun purge(plan: PurgePlan) = changeTrash {
        val removed = db.withTransaction {
            // A new arrival, restore/re-delete, or even a book rename invalidates confirmation.
            if (plan.versions.isEmpty() || plan != currentPlan(plan.sourceId)) return@withTransaction null
            val candidates = documents.trashHashes(plan.sourceId)
            val rows = if (plan.sourceId == null) documents.emptyTrash()
                else documents.purge(plan.sourceId, plan.versions.single().revision)
            check(rows == plan.versions.size)
            candidates
        } ?: return@changeTrash TrashResult.CHANGED
        // Never touch files until the delete has committed. Retain the write gate through GC.
        reclaim(removed)
        TrashResult.SUCCESS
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
                            val dateOfEntry = DiaryDates.parseDate(entry.diaryDate)
                                ?: return@withTransaction OpenDraftResult.NotFound
                            val now = clockProvider.now().toEpochMilli()
                            val photos = imageDao.imagesOf(entry.id)
                            OpenDraftResult.Ready(
                                draft = Draft(
                                    id = idGenerator(), draftOf = entry.id, baseRevision = entry.revision,
                                    diaryDate = dateOfEntry, minute = entry.minute, zoneId = entry.zoneId,
                                    title = entry.title, body = entry.body, mood = entry.mood, place = entry.place,
                                    createdMs = now, updatedMs = now, revision = 0,
                                    tags = tagDao.tagsOf(entry.id),
                                    images = photos.map { it.sha256 },
                                    placements = photos.map { ImagePlacement(it.offset16, it.caption) },
                                ),
                                currentUpdatedMs = entry.updatedMs,
                            )
                        }
                    } else {
                        val now = clockProvider.now().toEpochMilli()
                        OpenDraftResult.Ready(
                            Draft(
                                id = idGenerator(), draftOf = null, baseRevision = null,
                                diaryDate = date, minute = DiaryDates.defaultMinute(clockProvider),
                                zoneId = clockProvider.zone().id, title = "", body = "",
                                mood = null, place = null, createdMs = now, updatedMs = now, revision = 0,
                            ),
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
                revision = row.revision,
                thumb = row.thumb,
            )
        }

    override suspend fun attachImage(
        draftId: String,
        expectedRevision: Long,
        snapshot: DraftSnapshot,
        target: ImageInsertion?,
        source: ImageSource,
    ): ImageAttachResult {
        val files = store ?: return ImageAttachResult.Rejected(ImageIssue.WRITE_FAILED)
        if (snapshot.images.size >= DraftRules.MAX_IMAGES) return ImageAttachResult.Rejected(ImageIssue.LIMIT)
        val normalized = DraftRules.normalize(snapshot)
        DraftRules.validationError(normalized)?.let {
            return ImageAttachResult.SaveFailed(DraftSaveResult.Invalid(it))
        }
        return try {
            files.stage(source) { image ->
                val hash = image.asset.sha256
                if (hash in snapshot.images) return@stage ImageAttachResult.Rejected(ImageIssue.DUPLICATE)
                val next = normalized.withImage(hash, target)
                DraftRules.validationError(next)?.let {
                    return@stage ImageAttachResult.SaveFailed(DraftSaveResult.Invalid(it))
                }
                writeGate.withLock {
                    currentCoroutineContext().ensureActive()
                    files.promote(image)
                    when (val save = saveLocked(draftId, expectedRevision, next, image.asset)) {
                        is DraftSaveResult.Success -> ImageAttachResult.Added(hash, save)
                        else -> ImageAttachResult.SaveFailed(save)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImageRejected) {
            ImageAttachResult.Rejected(e.issue)
        } catch (_: SecurityException) {
            ImageAttachResult.Rejected(ImageIssue.READ_FAILED)
        } catch (_: IOException) {
            ImageAttachResult.Rejected(ImageIssue.READ_FAILED)
        } catch (_: Exception) {
            ImageAttachResult.Rejected(ImageIssue.WRITE_FAILED)
        }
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
                val old = if (store != null && expectedRevision > 0) hashes(draftId) else emptyList()
                val result = saveLocked(draftId, expectedRevision, normalized)
                if (result is DraftSaveResult.Success) reclaim(old - normalized.images.toSet())
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftSaveResult.Failure(e)
        }
    }

    private suspend fun hashes(id: String) = imageDao.imagesOf(id).map { it.sha256 }

    // A failed maintenance pass must not turn an acknowledged save into a failed write.
    private suspend fun reclaim(hashes: List<String>) {
        try {
            for (batch in hashes.chunked(50)) store?.reclaimLocked(db, batch)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Retry at next startup.
        }
    }

    private suspend fun saveLocked(
        draftId: String,
        expectedRevision: Long,
        normalized: DraftSnapshot,
        asset: AssetEntity? = null,
    ): DraftSaveResult = db.withTransaction {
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
            val forcedStale = normalized.draftOf != null &&
                (original == null || original.revision != normalized.baseRevision)
            if (original != null && documents.getDraftForEntry(original.id) != null) {
                return@withTransaction DraftSaveResult.StaleRevision
            }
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
                baseRevision = normalized.baseRevision.takeIf { original != null },
                bookId = null,
                ordinal = null,
                sourceId = null,
            )
            documents.insert(entity)
            replaceChildren(draftId, normalized.tags, normalized.images, normalized.placements, asset)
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
            replaceChildren(draftId, normalized.tags, normalized.images, normalized.placements, asset)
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

    private suspend fun validateDraft(draft: DocumentEntity): EntryValidationResult {
        val date = DiaryDates.parseDate(draft.diaryDate)
        val images = imageDao.imagesOf(draft.id)
        if (date == null || !MetadataRules.valid(draft.mood, draft.place, tagDao.tagsOf(draft.id)) ||
            !DraftRules.validImages(images.map { it.sha256 }) ||
            images.withIndex().any { (position, image) -> image.position != position }
        ) return EntryValidationResult.Invalid(EntryValidationError.InvalidCharacters(EntryField.CONTENT))
        if (store != null && images.any { image ->
                val asset = db.assetDao().getById(image.sha256)
                val file = store.original(image.sha256)
                asset == null || !file.isFile || !file.canRead() || file.length() != asset.bytes ||
                    file.digest() != image.sha256
            }
        ) return EntryValidationResult.Invalid(EntryValidationError.MissingImage)
        return EntryRules.validate(draft.title, draft.body, date, draft.minute, draft.zoneId, images.isNotEmpty())
    }

    override suspend fun commitDraft(
        draftId: String,
        expectedRevision: Long,
    ): DraftCommitResult {
        return try {
            writeGate.withLock {
                val old = if (store != null) documents.getById(draftId)?.draftOf?.let { hashes(it) }.orEmpty() else emptyList()
                val result = db.withTransaction {
                    val draft = documents.getById(draftId)
                    if (draft == null || draft.kind != KIND_DRAFT || draft.deletedMs != null) {
                        return@withTransaction DraftCommitResult.NotFound
                    }
                    if (draft.revision != expectedRevision) {
                        return@withTransaction DraftCommitResult.StaleRevision
                    }
                    val validation = validateDraft(draft)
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
                if (result is DraftCommitResult.Success) reclaim(old)
                result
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
                    val validation = validateDraft(draft)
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
                val old = if (store != null) hashes(draftId) else emptyList()
                val result = db.withTransaction {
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
                    if (documents.deleteDraft(draftId, expectedRevision) == 1) {
                        DraftDiscardResult.Success
                    } else {
                        DraftDiscardResult.StaleRevision
                    }
                }
                if (result is DraftDiscardResult.Success) reclaim(old)
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DraftDiscardResult.Failure(e)
        }
    }

    private suspend fun replaceChildren(
        documentId: String,
        tagList: List<String>,
        imageHashes: List<String>,
        placements: List<ImagePlacement>,
        asset: AssetEntity?,
    ) {
        if (asset != null) {
            val existing = db.assetDao().getById(asset.sha256)
            if (existing == null) db.assetDao().insert(asset) else check(existing == asset)
        }
        tagDao.deleteTags(documentId)
        val distinctTags = tagList.distinct()
        if (distinctTags.isNotEmpty()) {
            tagDao.insertAll(distinctTags.map { DocumentTagEntity(documentId, it) })
        }
        imageDao.deleteImages(documentId)
        if (imageHashes.isNotEmpty()) {
            imageDao.insertAll(
                imageHashes.mapIndexed { position, sha ->
                    val slot = placements.getOrNull(position)
                    DocumentImageEntity(documentId, position, sha, slot?.offset16, slot?.caption.orEmpty())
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
                    image.copy(documentId = entryId, position = position)
                },
            )
        }
    }

    private suspend fun DocumentEntity.toDraft(): Draft? {
        if (kind != KIND_DRAFT || deletedMs != null) return null
        val date = DiaryDates.parseDate(diaryDate) ?: return null
        val photos = imageDao.imagesOf(id)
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
            images = photos.map { it.sha256 },
            placements = photos.map { ImagePlacement(it.offset16, it.caption) },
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


    override suspend fun books(): List<BookSummary> =
        db.bookDao().summaries().map { it.toSummary() }

    override suspend fun book(bookId: String): BookDetail? = db.withTransaction {
        val row = db.bookDao().summary(bookId) ?: return@withTransaction null
        val chapters = documents.chapters(bookId).mapNotNull { chapter ->
            val date = DiaryDates.parseDate(chapter.diaryDate) ?: return@mapNotNull null
            BookChapterSummary(
                id = chapter.id,
                ordinal = chapter.ordinal,
                sourceId = chapter.sourceId,
                diaryDate = date,
                minute = chapter.minute,
                title = chapter.title,
                preview = chapter.preview,
                imageCount = chapter.imageCount,
            )
        }
        val anchor = db.anchorDao().get(bookId, KIND_PROGRESS)
        val bookmark = db.anchorDao().get(bookId, KIND_BOOKMARK)
        BookDetail(
            summary = row.toSummary(),
            chapters = chapters,
            progress = anchor?.let { BookProgress(it.ordinal, it.block, it.offset16) },
            bookmark = bookmark?.let { BookProgress(it.ordinal, it.block, it.offset16) },
        )
    }

    override suspend fun readingChapter(bookId: String, ordinal: Int): ReadingChapter? = db.withTransaction {
        val chapter = documents.chapterDocument(bookId, ordinal) ?: return@withTransaction null
        val date = DiaryDates.parseDate(chapter.diaryDate) ?: return@withTransaction null
        val photos = imageDao.imagesOf(chapter.id)
        ReadingChapter(
            id = chapter.id,
            ordinal = chapter.ordinal ?: return@withTransaction null,
            title = chapter.title,
            body = chapter.body,
            diaryDate = date,
            minute = chapter.minute,
            images = photos.map { it.sha256 },
            placements = photos.map { ImagePlacement(it.offset16, it.caption) },
        )
    }

    override suspend fun saveProgress(bookId: String, progress: BookProgress): ProgressSaveResult =
        saveAnchor(bookId, progress, KIND_PROGRESS)

    override suspend fun saveBookmark(bookId: String, progress: BookProgress): ProgressSaveResult =
        saveAnchor(bookId, progress, KIND_BOOKMARK)

    override suspend fun clearBookmark(bookId: String): ProgressSaveResult = try {
        writeGate.withLock {
            db.withTransaction {
                db.anchorDao().delete(bookId, KIND_BOOKMARK)
                ProgressSaveResult.Success
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ProgressSaveResult.Failure(e)
    }

    private suspend fun saveAnchor(
        bookId: String,
        progress: BookProgress,
        kind: String,
    ): ProgressSaveResult = try {
        writeGate.withLock {
            db.withTransaction {
                val chapter = documents.chapterDocument(bookId, progress.ordinal)
                    ?: return@withTransaction ProgressSaveResult.NotFound
                val images = imageDao.imagesOf(chapter.id)
                val normalized = ReadingProgressRules.normalize(progress, chapter.body, images.size)
                    ?: return@withTransaction ProgressSaveResult.Invalid
                val now = clockProvider.now().toEpochMilli()
                val updated = db.anchorDao().update(
                    bookId = bookId,
                    kind = kind,
                    ordinal = normalized.ordinal,
                    block = normalized.block,
                    offset16 = normalized.offset16,
                    now = now,
                )
                if (updated == 0) {
                    db.anchorDao().insert(
                        AnchorEntity(
                            bookId = bookId,
                            kind = kind,
                            ordinal = normalized.ordinal,
                            block = normalized.block,
                            offset16 = normalized.offset16,
                            updatedMs = now,
                        ),
                    )
                }
                ProgressSaveResult.Success
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ProgressSaveResult.Failure(e)
    }

    override suspend fun bookCandidate(entryId: String): BookCandidate? =
        documents.bookCandidate(entryId)?.toCandidate()

    override suspend fun bookCandidates(
        query: BookPickQuery,
        after: BookCursor?,
        limit: Int,
    ): BookPickPage {
        require(limit in 1..200)
        if (query.from != null && query.to != null) require(query.from <= query.to)
        val from = query.from?.let(DiaryDates::formatDate)
        val to = query.to?.let(DiaryDates::formatDate)
        val tag = query.tag?.trim()?.takeIf { it.isNotEmpty() }
        val rows = documents.bookCandidates(
            fromDate = from,
            toDate = to,
            tag = tag,
            afterDate = after?.diaryDate?.let(DiaryDates::formatDate),
            afterMinute = after?.minute,
            afterId = after?.entryId,
            limit = limit + 1,
        )
        val items = rows.take(limit).map { it.toCandidate() }
        val next = if (rows.size > limit) {
            items.lastOrNull()?.let { BookCursor(it.diaryDate, it.minute, it.entryId) }
        } else {
            null
        }
        return BookPickPage(items, next)
    }

    override suspend fun createBook(spec: BookSpec): BookCreateResult {
        BookRules.validate(spec)?.let { return BookCreateResult.Invalid(it) }
        val title = BookRules.normalizeTitle(spec.title)
        val now = clockProvider.now().toEpochMilli()
        return try {
            writeGate.withLock {
                db.withTransaction {
                    val changed = mutableListOf<String>()
                    val missingImages = mutableListOf<String>()
                    val sourceImages = mutableMapOf<String, Int>()
                    val sourceTags = mutableMapOf<String, Int>()
                    for (ref in spec.entries) {
                        val source = documents.getById(ref.entryId)
                        if (source == null || source.kind != KIND_ENTRY || source.deletedMs != null ||
                            source.draftOf != null || source.revision != ref.revision
                        ) {
                            changed += ref.entryId
                            continue
                        }
                        val hashes = imageDao.imagesOf(ref.entryId).map { it.sha256 }
                        sourceImages[ref.entryId] = hashes.size
                        sourceTags[ref.entryId] = tagDao.tagsOf(ref.entryId).size
                        if (store != null && hashes.any { hash ->
                                val asset = db.assetDao().getById(hash)
                                val file = store.original(hash)
                                asset == null || !file.isFile || !file.canRead() ||
                                    file.length() != asset.bytes || file.digest() != hash
                            }
                        ) {
                            missingImages += ref.entryId
                        }
                    }
                    if (changed.isNotEmpty()) {
                        return@withTransaction BookCreateResult.Invalid(
                            BookValidationError.EntriesChanged(changed),
                        )
                    }
                    if (missingImages.isNotEmpty()) {
                        return@withTransaction BookCreateResult.Invalid(
                            BookValidationError.ImageMissing(missingImages),
                        )
                    }
                    val bookId = idGenerator()
                    db.bookDao().insert(BookEntity(bookId, title, spec.cover, now))
                    spec.entries.forEachIndexed { ordinal, ref ->
                        val chapterId = idGenerator()
                        val rows = documents.chapter(
                            chapterId = chapterId,
                            bookId = bookId,
                            ordinal = ordinal,
                            id = ref.entryId,
                            rev = ref.revision,
                            now = now,
                        )
                        if (rows <= 0L) throw IllegalStateException("book source changed during create")
                        imageDao.copyImages(chapterId, ref.entryId)
                        if (imageDao.imagesOf(chapterId).size != sourceImages.getValue(ref.entryId)) {
                            throw IllegalStateException("book image copy mismatch")
                        }
                        tagDao.copyTags(chapterId, ref.entryId)
                        if (tagDao.tagsOf(chapterId).size != sourceTags.getValue(ref.entryId)) {
                            throw IllegalStateException("book tag copy mismatch")
                        }
                    }
                    val stored = documents.chapters(bookId)
                    if (stored.size != spec.entries.size ||
                        stored.withIndex().any { (index, chapter) -> chapter.ordinal != index } ||
                        stored.any { it.sourceId == null }
                    ) {
                        throw IllegalStateException("book chapter audit failed")
                    }
                    BookCreateResult.Success(bookId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BookCreateResult.Failure(e)
        }
    }

    override suspend fun renameBook(bookId: String, title: String): BookUpdateResult {
        if (!BookRules.validTitle(title)) {
            return BookUpdateResult.Invalid(BookValidationError.InvalidTitle)
        }
        val normalized = BookRules.normalizeTitle(title)
        return try {
            writeGate.withLock {
                db.withTransaction {
                    if (db.bookDao().rename(bookId, normalized) == 1) BookUpdateResult.Success
                    else BookUpdateResult.NotFound
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BookUpdateResult.Failure(e)
        }
    }

    override suspend fun deleteBook(bookId: String): BookUpdateResult = try {
        writeGate.withLock {
            val result = db.withTransaction {
                val hashes = documents.bookHashes(bookId)
                if (db.bookDao().delete(bookId) == 1) {
                    BookUpdateResult.Success to hashes
                } else {
                    BookUpdateResult.NotFound to emptyList()
                }
            }
            if (result.first == BookUpdateResult.Success) reclaim(result.second)
            result.first
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        BookUpdateResult.Failure(e)
    }

    private fun BookSummaryRow.toSummary(): BookSummary = BookSummary(
        id = id,
        title = title,
        cover = cover,
        createdMs = createdMs,
        chapterCount = chapterCount,
        imageCount = imageCount,
    )

    private fun BookCandidateRow.toCandidate(): BookCandidate = BookCandidate(
        entryId = id,
        diaryDate = DiaryDates.parseDate(diaryDate) ?: error("invalid diary_date in book picker"),
        minute = minute,
        revision = revision,
        title = title,
        preview = preview,
        imageCount = imageCount,
        thumb = thumb,
    )

    private companion object {
        const val KIND_PROGRESS = "PROGRESS"
        const val KIND_BOOKMARK = "BOOKMARK"
        const val KIND_ENTRY = "ENTRY"
        const val KIND_DRAFT = "DRAFT"
    }
}
