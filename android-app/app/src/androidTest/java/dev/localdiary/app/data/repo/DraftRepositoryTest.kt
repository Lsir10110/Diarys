package dev.localdiary.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.TEST_SHA
import dev.localdiary.app.data.db.TEST_SHA_2
import dev.localdiary.app.data.db.testAsset
import dev.localdiary.app.data.db.testImage
import dev.localdiary.app.data.db.testTag
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.DraftDiscardResult
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.OpenDraftResult
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.db.testBook
import dev.localdiary.app.domain.model.EntryQuery
import java.time.YearMonth
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DraftRepositoryTest {
    private lateinit var database: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clock = MutableClock(
        instant = Instant.parse("2026-12-16T02:00:00Z"),
        zoneId = ZoneId.of("Asia/Shanghai"),
    )
    private var nextId = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock) { id() }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun openExistingCopiesAssociationsAndCommitUpdatesOriginalOnlyAtTheEnd() = runBlocking {
        val entryId = (repository.createEntry(input(title = "原文", body = "原正文")) as SaveEntryResult.Success).entryId
        database.documentTagDao().insert(testTag(entryId, "旅行"))
        database.assetDao().insert(testAsset(TEST_SHA))
        database.assetDao().insert(testAsset(TEST_SHA_2))
        database.documentImageDao().insert(testImage(entryId, 0, TEST_SHA))

        val opened = repository.openDraft(entryId, date) as OpenDraftResult.Ready
        assertFalse(opened.restored)
        assertEquals(entryId, opened.draft.draftOf)
        assertEquals(1L, opened.draft.baseRevision)
        assertEquals("原文", opened.draft.title)
        assertEquals(listOf("旅行"), opened.draft.tags)
        assertEquals(listOf(TEST_SHA), opened.draft.images)

        val again = repository.openDraft(entryId, date) as OpenDraftResult.Ready
        assertFalse(again.restored)
        assertEquals(0L, again.draft.revision)
        assertTrue(repository.drafts().isEmpty())

        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val flushed = repository.flushDraft(
            opened.draft.id,
            opened.draft.revision,
            DraftSnapshot(
                title = "新标题",
                body = "新正文",
                diaryDate = date,
                minute = 605,
                zoneId = "Asia/Shanghai",
                draftOf = entryId,
                baseRevision = 1L,
                mood = "HAPPY",
                place = "杭州",
                tags = listOf("旅行", "新标签"),
                images = listOf(TEST_SHA_2, TEST_SHA),
            ),
        ) as DraftSaveResult.Success
        assertEquals(1L, flushed.revision)
        assertTrue((repository.openDraft(entryId, date) as OpenDraftResult.Ready).restored)
        assertFalse(flushed.staleBase)

        val untouched = repository.getEntry(entryId)!!
        assertEquals("原文", untouched.title)
        assertEquals(1L, untouched.revision)
        assertEquals(listOf("旅行"), database.documentTagDao().tagsOf(entryId))
        assertEquals(listOf(TEST_SHA), database.documentImageDao().imagesOf(entryId).map { it.sha256 })

        val committed = repository.commitDraft(opened.draft.id, flushed.revision)
        assertEquals(DraftCommitResult.Success(entryId, 2), committed)
        val updated = repository.getEntry(entryId)!!
        assertEquals("新标题", updated.title)
        assertEquals("新正文", updated.body)
        assertEquals(605, updated.minute)
        assertEquals("HAPPY", updated.mood)
        assertEquals("杭州", updated.place)
        assertEquals(2L, updated.revision)
        assertEquals(listOf("新标签", "旅行"), database.documentTagDao().tagsOf(entryId))
        assertEquals(
            listOf(TEST_SHA_2, TEST_SHA),
            database.documentImageDao().imagesOf(entryId).map { it.sha256 },
        )
        assertEquals(OpenDraftResult.NotFound, repository.openDraftById(opened.draft.id))
        assertTrue(repository.drafts().isEmpty())
    }

    @Test
    fun conflictKeepsBothVersionsAndSaveAsNewPreservesChildren() = runBlocking {
        val originalId = (repository.createEntry(input(title = "原文", body = "原正文")) as SaveEntryResult.Success).entryId
        database.documentTagDao().insert(testTag(originalId, "旧标签"))
        database.assetDao().insert(testAsset(TEST_SHA))
        database.assetDao().insert(testAsset(TEST_SHA_2))
        database.documentImageDao().insert(testImage(originalId, 0, TEST_SHA))

        val opened = repository.openDraft(originalId, date) as OpenDraftResult.Ready
        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val flushed = repository.flushDraft(
            opened.draft.id,
            opened.draft.revision,
            DraftSnapshot(
                title = "草稿新标题",
                body = "草稿新正文",
                diaryDate = date,
                minute = 610,
                zoneId = "Asia/Shanghai",
                draftOf = originalId,
                baseRevision = 1L,
                mood = "CALM",
                place = "苏州",
                tags = listOf("新标签"),
                images = listOf(TEST_SHA_2),
            ),
        ) as DraftSaveResult.Success

        clock.instant = Instant.parse("2026-12-16T02:00:02Z")
        val external = repository.updateEntry(
            originalId,
            1L,
            EntryDraftInput("外部修改", "外部正文", date, 600, "Asia/Shanghai"),
        )
        assertTrue(external is SaveEntryResult.Success)

        val conflict = repository.commitDraft(opened.draft.id, flushed.revision)
        assertEquals(
            DraftCommitResult.Conflict(flushed.updatedMs, repository.getEntry(originalId)!!.updatedMs),
            conflict,
        )
        assertEquals("外部修改", repository.getEntry(originalId)!!.title)
        assertEquals(2L, repository.getEntry(originalId)!!.revision)
        val stale = repository.openDraftById(opened.draft.id) as OpenDraftResult.Ready
        assertTrue(stale.staleBase)
        assertEquals("草稿新标题", stale.draft.title)

        val savedAsNew = repository.saveDraftAsNew(opened.draft.id, flushed.revision)
        assertEquals(DraftCommitResult.Success(opened.draft.id, 2), savedAsNew)
        val newEntry = repository.getEntry(opened.draft.id)!!
        assertEquals("草稿新标题", newEntry.title)
        assertEquals("草稿新正文", newEntry.body)
        assertEquals("CALM", newEntry.mood)
        assertEquals("苏州", newEntry.place)
        assertEquals(2L, newEntry.revision)
        assertFalse(newEntry.favorite)
        assertEquals("外部修改", repository.getEntry(originalId)!!.title)
        assertEquals(listOf("新标签"), database.documentTagDao().tagsOf(opened.draft.id))
        assertEquals(listOf(TEST_SHA_2), database.documentImageDao().imagesOf(opened.draft.id).map { it.sha256 })
        assertEquals(2, repository.timeline(null).size)
    }

    @Test
    fun discardRemovesOnlyTheDraftAndIsIdempotent() = runBlocking {
        val originalId = (repository.createEntry(input(title = "原文", body = "原正文")) as SaveEntryResult.Success).entryId
        val opened = repository.openDraft(originalId, date) as OpenDraftResult.Ready
        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val flushed = repository.flushDraft(
            opened.draft.id,
            opened.draft.revision,
            opened.draft.toSnapshot().copy(title = "未完成"),
        ) as DraftSaveResult.Success

        assertEquals(
            DraftDiscardResult.StaleRevision,
            repository.discardDraft(opened.draft.id, flushed.revision - 1),
        )
        assertEquals(
            DraftDiscardResult.Success,
            repository.discardDraft(opened.draft.id, flushed.revision),
        )
        assertEquals("原文", repository.getEntry(originalId)!!.title)
        assertEquals(OpenDraftResult.NotFound, repository.openDraftById(opened.draft.id))
        assertEquals(DraftDiscardResult.Success, repository.discardDraft(opened.draft.id, 99))
    }

    @Test
    fun validationAndRevisionChecksRejectFlushAndLateFlushCannotResurrectDraft() = runBlocking {
        val opened = repository.openDraft(null, date) as OpenDraftResult.Ready
        val draftId = opened.draft.id

        assertEquals(
            DraftSaveResult.Invalid(EntryValidationError.TooLong(EntryField.TITLE, 80)),
            repository.flushDraft(draftId, 0L, opened.draft.toSnapshot().copy(title = "a".repeat(81))),
        )
        assertEquals(null, database.documentDao().getById(draftId))

        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val first = repository.flushDraft(
            draftId,
            0L,
            opened.draft.toSnapshot().copy(title = "第一篇", body = "正文一"),
        ) as DraftSaveResult.Success
        assertEquals(1L, first.revision)
        assertEquals(
            DraftSaveResult.StaleRevision,
            repository.flushDraft(draftId, 0L, opened.draft.toSnapshot().copy(body = "旧回调")),
        )
        assertEquals("第一篇", repository.openDraftById(draftId).let {
            (it as OpenDraftResult.Ready).draft.title
        })

        val committed = repository.commitDraft(draftId, first.revision)
        assertEquals(DraftCommitResult.Success(draftId, 2), committed)
        assertEquals("ENTRY", database.documentDao().getById(draftId)!!.kind)
        assertEquals(
            DraftSaveResult.NotFound,
            repository.flushDraft(draftId, first.revision, opened.draft.toSnapshot().copy(body = "迟到回调")),
        )
        assertEquals("正文一", repository.getEntry(draftId)!!.body)
        assertEquals(0, database.documentDao().drafts().size)
        assertTrue(repository.drafts().isEmpty())
    }

    @Test
    fun firstFlushWithRevisionZeroCreatesDraftAndDraftBoxOrdersNonEmptyOnly() = runBlocking {
        val entryId = (repository.createEntry(input(title = "原文", body = "原正文")) as SaveEntryResult.Success).entryId
        val started = repository.openDraft(entryId, date) as OpenDraftResult.Ready
        assertEquals(0L, started.draft.revision)

        clock.instant = Instant.parse("2026-12-16T02:00:02Z")
        val adopted = repository.flushDraft(
            started.draft.id,
            0L,
            DraftSnapshot(
                title = "首次落盘",
                body = "正文",
                diaryDate = date,
                minute = 600,
                zoneId = "Asia/Shanghai",
                draftOf = entryId,
                baseRevision = 1L,
            ),
        ) as DraftSaveResult.Success
        assertEquals(1L, adopted.revision)
        assertFalse(adopted.staleBase)
        val restored = repository.openDraftById(started.draft.id) as OpenDraftResult.Ready
        assertEquals(entryId, restored.draft.draftOf)
        assertEquals(1L, restored.draft.baseRevision)

        val blank = repository.openDraft(null, date) as OpenDraftResult.Ready
        assertEquals(listOf("首次落盘"), repository.drafts().map { it.title })
        clock.instant = Instant.parse("2026-12-16T02:00:03Z")
        repository.flushDraft(started.draft.id, 1L, restored.draft.toSnapshot().copy(body = "更新的草稿"))
        clock.instant = Instant.parse("2026-12-16T02:00:04Z")
        repository.flushDraft(
            blank.draft.id,
            blank.draft.revision,
            blank.draft.toSnapshot().copy(title = "另一篇草稿"),
        )
        assertEquals(
            listOf("另一篇草稿", "首次落盘"),
            repository.drafts().map { it.title },
        )
    }

    @Test
    fun writeFailureRollsBackBothFlushAndCommit() = runBlocking {
        val originalId = (repository.createEntry(input(title = "原文", body = "原正文")) as SaveEntryResult.Success).entryId
        val opened = repository.openDraft(originalId, date) as OpenDraftResult.Ready

        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_draft_tag BEFORE INSERT ON document_tag " +
                "WHEN NEW.document_id = '${opened.draft.id}' " +
                "BEGIN SELECT RAISE(ABORT, 'disk full'); END",
        )
        val failedFlush = repository.flushDraft(
            opened.draft.id,
            opened.draft.revision,
            opened.draft.toSnapshot().copy(
                title = "不应落盘",
                body = "也不应落盘",
                tags = listOf("失败标签"),
            ),
        )
        assertTrue(failedFlush is DraftSaveResult.Failure)
        assertEquals(OpenDraftResult.NotFound, repository.openDraftById(opened.draft.id))
        assertEquals("原文", repository.getEntry(originalId)!!.title)

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_draft_tag")
        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val flushed = repository.flushDraft(
            opened.draft.id,
            opened.draft.revision,
            opened.draft.toSnapshot().copy(title = "新标题", body = "新正文", tags = listOf("新标签")),
        ) as DraftSaveResult.Success

        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_entry_tag BEFORE INSERT ON document_tag " +
                "WHEN NEW.document_id = '$originalId' " +
                "BEGIN SELECT RAISE(ABORT, 'disk full'); END",
        )
        val failedCommit = repository.commitDraft(opened.draft.id, flushed.revision)
        assertTrue(failedCommit is DraftCommitResult.Failure)
        val original = repository.getEntry(originalId)!!
        assertEquals("原文", original.title)
        assertEquals("原正文", original.body)
        assertEquals(1L, original.revision)
        assertTrue(database.documentTagDao().tagsOf(originalId).isEmpty())
        val draft = (repository.openDraftById(opened.draft.id) as OpenDraftResult.Ready).draft
        assertEquals("新标题", draft.title)
        assertEquals(flushed.revision, draft.revision)
        assertEquals(listOf("新标签"), draft.tags)
    }

    @Test
    fun lazyInsertPreservesOpeningRevisionAndMetadataOnlyDraftIsVisible() = runBlocking {
        val repo = RoomDiaryRepository(database, clock)
        val original = repo.createEntry(input("原文", "旧版")) as SaveEntryResult.Success
        val opened = (repo.openDraft(original.entryId, date) as OpenDraftResult.Ready).draft
        assertEquals(0L, opened.revision)
        assertEquals(null, database.documentDao().getById(opened.id))
        repo.updateEntry(original.entryId, 1L, input("新版本", "新版"))
        val saved = repo.flushDraft(opened.id, 0, opened.toSnapshot().copy(body = "我的修改"))
            as DraftSaveResult.Success
        assertTrue(saved.staleBase)
        assertTrue(repo.commitDraft(opened.id, 1) is DraftCommitResult.Conflict)
        assertEquals("新版", repo.getEntry(original.entryId)!!.body)
        val copy = repo.saveDraftAsNew(opened.id, 1) as DraftCommitResult.Success
        assertEquals(4, java.util.UUID.fromString(copy.entryId).version())
        val blank = (repo.openDraft(null, date) as OpenDraftResult.Ready).draft
        assertTrue(repo.drafts().isEmpty())
        repo.flushDraft(blank.id, 0, blank.toSnapshot().copy(minute = 1))
        assertEquals(blank.id, repo.drafts().single().id)
        assertEquals(1L, repo.drafts().single().revision)
        assertEquals(DraftDiscardResult.Success, repo.discardDraft(blank.id, 1))
    }

    @Test
    fun textAfterLongBlankPrefixDoesNotBecomeAnImageTitle() = runBlocking {
        repository.createEntry(input("", "\n".repeat(110) + "清晨"))
        assertEquals("清晨", repository.timeline(null).single().preview)
    }

    @Test fun calendarAndSearchOnlySeeLiveEntriesWithExactFiltersAndLiteralText() = runBlocking {
        val leap = LocalDate.of(2028, 2, 29)
        val docs = database.documentDao()
        val rows = (1..65).map { testEntry("id-$it", diaryDate = leap.toString()) }
        docs.insertAll(rows)
        docs.insert(testEntry("trash", diaryDate = leap.toString(), deletedMs = 99, place = "已删"))
        docs.insert(testEntry("last", diaryDate = "9999-12-31"))
        docs.insert(testEntry("first", diaryDate = "0001-01-01"))
        database.bookDao().insert(testBook("book-1"))
        docs.chapter("copy", "book-1", 0, "id-1", 1, 10)
        val draft = (repository.openDraft("id-1", leap) as OpenDraftResult.Ready).draft
        val input = draft.toSnapshot().copy(title = "渡口", body = "100%_Alpha",
            mood = "SAD", place = "  湖边  ", tags = listOf("Trip", "旅途"))
        assertTrue(repository.flushDraft(draft.id, 0, input) is DraftSaveResult.Success)
        assertTrue(repository.activeTags().isEmpty())
        assertTrue(repository.places().isEmpty())
        assertTrue(repository.search(EntryQuery("渡口"), 0).isEmpty())
        assertTrue(repository.setFavorite("id-1", 1, true))
        assertFalse(repository.setFavorite("id-1", 1, false))
        assertFalse(repository.setFavorite("trash", 1, true))
        assertFalse(repository.setFavorite("copy", 1, true))
        val resumed = (repository.openDraftById(draft.id) as OpenDraftResult.Ready).draft
        assertEquals(2L, resumed.baseRevision)
        assertEquals(1L, resumed.revision)
        assertEquals("湖边", resumed.place)
        assertEquals("SAD", resumed.mood)
        assertEquals(input.tags, resumed.tags)
        assertTrue(repository.flushDraft(draft.id, 1, input) is DraftSaveResult.Success)
        assertTrue(repository.commitDraft(draft.id, 2) is DraftCommitResult.Success)
        val saved = repository.getEntry("id-1")!!
        assertTrue(saved.favorite)
        assertEquals(input.tags, saved.tags)
        assertEquals(input.tags, repository.activeTags())
        assertEquals(listOf("湖边"), repository.places())
        clock.zoneId = ZoneId.of("Pacific/Honolulu")
        assertEquals(mapOf(leap to 65), repository.month(YearMonth.from(leap)))
        assertEquals(1, repository.month(YearMonth.of(9999, 12)).values.single())
        assertEquals(1, repository.month(YearMonth.of(1, 1)).values.single())
        val day = EntryQuery(day = leap)
        assertEquals(rows.map { it.id }.sortedDescending(),
            listOf(0, 30, 60).flatMap { repository.search(day, it) }.map { it.id })
        val q = day.copy(favorite = true, tag = "Trip", mood = "SAD", place = "湖边")
        for (term in listOf(" 渡口 ", "100%", "_", "aLPHA", "湖", "旅途", "trip")) {
            assertEquals("id-1", repository.search(q.copy(text = term), 0).single().id)
        }
        for (wrong in listOf(q.copy(tag = "trip"), q.copy(place = "湖"), q.copy(mood = "CALM"))) {
            assertTrue(repository.search(wrong, 0).isEmpty())
        }
        assertTrue(repository.setFavorite("id-1", saved.revision, false))
        assertTrue(repository.search(q, 0).isEmpty())
    }

    @Test fun favoriteCannotRebaseAConflictingEditOrPartiallyCommit() = runBlocking {
        val docs = database.documentDao()
        docs.insert(testEntry("source"))
        val draft = (repository.openDraft("source", date) as OpenDraftResult.Ready).draft
        repository.flushDraft(draft.id, 0, draft.toSnapshot().copy(body = "编辑中"))
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_base BEFORE UPDATE OF base_revision ON document BEGIN SELECT RAISE(ABORT,'full'); END")
        assertTrue(runCatching { repository.setFavorite("source", 1, true) }.isFailure)
        assertFalse(repository.getEntry("source")!!.favorite)
        sql.execSQL("DROP TRIGGER reject_base")
        repository.updateEntry("source", 1, input("原文已更新", "新正文"))
        assertTrue(repository.setFavorite("source", 2, true))
        assertTrue(repository.commitDraft(draft.id, 1) is DraftCommitResult.Conflict)
        assertEquals("原文已更新", repository.getEntry("source")!!.title)
    }

    @Test fun tenThousandEntriesSearchScansAllRowsForAbsentTerm() = runBlocking {
        val body = "雨停了，沿着河堤走回家。".repeat(16)
        repeat(50) { batch ->
            database.documentDao().insertAll(List(200) { testEntry("row-${batch * 200 + it}", body = body) })
        }
        val query = EntryQuery("未命中的关键词")
        repeat(3) { assertTrue(repository.search(query, 0).isEmpty()) }
        val elapsed = List(30) {
            kotlin.system.measureTimeMillis { assertTrue(repository.search(query, 0).isEmpty()) }
        }.sorted()
        android.util.Log.i("DiarySearchTest", "10000 rows, n=30, median=${elapsed[14]}ms, p95=${elapsed[28]}ms")
        assertEquals(30, repository.search(EntryQuery("雨停"), 0).size)
    }

    private fun input(title: String, body: String) = EntryDraftInput(
        title = title,
        body = body,
        diaryDate = date,
        minute = 600,
        zoneId = "Asia/Shanghai",
    )

    private val date: LocalDate = LocalDate.of(2026, 12, 16)

    private fun id(): String = String.format(java.util.Locale.US, "entry-%03d", nextId++)

    private fun dev.localdiary.app.domain.model.Draft.toSnapshot() = DraftSnapshot(
        title = title,
        body = body,
        diaryDate = diaryDate,
        minute = minute,
        zoneId = zoneId,
        draftOf = draftOf,
        baseRevision = baseRevision,
        mood = mood,
        place = place,
        tags = tags,
        images = images,
    )

    private class MutableClock(
        var instant: Instant,
        var zoneId: ZoneId,
    ) : ClockProvider {
        override fun now(): Instant = instant
        override fun zone(): ZoneId = zoneId
    }
}
