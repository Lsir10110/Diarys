package dev.localdiary.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.TEST_SHA
import dev.localdiary.app.data.db.testAsset
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.db.testImage
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.ProgressSaveResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: DiaryDb
    private var nextId = 0

    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-17T02:00:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }

    private lateinit var repository: RoomDiaryRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock, idGenerator = { "new-${nextId++}" })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun insertEntry(
        id: String,
        date: String = "2026-12-16",
        minute: Int = 600,
        title: String = "title-$id",
        body: String = "body-$id",
    ) {
        runBlocking {
            database.documentDao().insert(
                testEntry(id, diaryDate = date, minute = minute, title = title, body = body),
            )
        }
    }

    private fun spec(vararg refs: BookEntryRef) = BookSpec(
        title = "山路",
        cover = BookRules.COVER_CLOTH,
        entries = refs.toList(),
    )

    private fun BookCreateResult.success(): BookCreateResult.Success = when (this) {
        is BookCreateResult.Success -> this
        is BookCreateResult.Invalid -> error("createBook invalid: $this")
        is BookCreateResult.Failure -> throw AssertionError(
            "createBook failed: ${cause::class.java.name}: ${cause.message}",
            cause,
        )
    }

    @Test
    fun readingChapterReadsSnapshotInOrderWithoutChangingSourceEntries() = runBlocking {
        val body = "第一行\n第二行\uD83D\uDE00"
        insertEntry("e1", date = "2026-12-16", minute = 700, title = "第一篇", body = body)
        insertEntry("e2", date = "2026-12-15", minute = 600, title = "第二篇", body = "短正文")
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e1", 0))
        val created = repository.createBook(spec(BookEntryRef("e1", 1), BookEntryRef("e2", 1))).success()

        val first = repository.readingChapter(created.bookId, 0)
        assertNotNull(first)
        assertEquals(0, first!!.ordinal)
        assertEquals("第一篇", first.title)
        assertEquals(body, first.body)
        assertEquals(LocalDate.of(2026, 12, 16), first.diaryDate)
        assertEquals(700, first.minute)
        assertEquals(listOf(TEST_SHA), first.images)

        val second = repository.readingChapter(created.bookId, 1)
        assertNotNull(second)
        assertEquals(1, second!!.ordinal)
        assertEquals("第二篇", second.title)
        assertEquals("短正文", second.body)
        assertEquals(LocalDate.of(2026, 12, 15), second.diaryDate)
        assertEquals(600, second.minute)
        assertEquals(emptyList<String>(), second.images)

        assertNull(repository.readingChapter(created.bookId, 2))
        assertNull(repository.readingChapter("missing-book", 0))
        assertEquals(body, database.documentDao().getById("e1")!!.body)
    }

    @Test
    fun saveProgressInsertsThenUpdatesSingleAnchorWithNormalization() = runBlocking {
        insertEntry("e1", body = "abcdef")
        val created = repository.createBook(spec(BookEntryRef("e1", 1))).success()

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 0, 99)),
        )
        val first = database.anchorDao().get(created.bookId, "PROGRESS")!!
        assertEquals(0, first.ordinal)
        assertEquals(0, first.block)
        assertEquals(6, first.offset16)
        assertEquals(clock.now().toEpochMilli(), first.updatedMs)

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 0, 2)),
        )
        val second = database.anchorDao().get(created.bookId, "PROGRESS")!!
        assertEquals(2, second.offset16)
        assertEquals(0, second.ordinal)
        assertEquals(0, second.block)

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 0, -4)),
        )
        assertEquals(0, database.anchorDao().get(created.bookId, "PROGRESS")!!.offset16)
    }

    @Test
    fun saveProgressNormalizesSurrogateBoundaryAndImageOffsets() = runBlocking {
        insertEntry("e1", body = "a\uD83D\uDE00b")
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e1", 0))
        val created = repository.createBook(spec(BookEntryRef("e1", 1))).success()

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 0, 2)),
        )
        assertEquals(1, database.anchorDao().get(created.bookId, "PROGRESS")!!.offset16)

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 1, 55)),
        )
        val imageAnchor = database.anchorDao().get(created.bookId, "PROGRESS")!!
        assertEquals(0, imageAnchor.ordinal)
        assertEquals(1, imageAnchor.block)
        assertEquals(0, imageAnchor.offset16)
    }

    @Test
    fun saveProgressRejectsMissingChaptersAndInvalidBlocksWithoutWriting() = runBlocking {
        insertEntry("e1")
        val created = repository.createBook(spec(BookEntryRef("e1", 1))).success()

        assertEquals(
            ProgressSaveResult.NotFound,
            repository.saveProgress(created.bookId, BookProgress(9, 0, 0)),
        )
        assertEquals(
            ProgressSaveResult.NotFound,
            repository.saveProgress("missing-book", BookProgress(0, 0, 0)),
        )
        assertEquals(
            ProgressSaveResult.Invalid,
            repository.saveProgress(created.bookId, BookProgress(0, 2, 0)),
        )
        assertEquals(
            ProgressSaveResult.Invalid,
            repository.saveProgress(created.bookId, BookProgress(0, -1, 0)),
        )
        assertNull(database.anchorDao().get(created.bookId, "PROGRESS"))
    }

    @Test
    fun bookmarkIsSingleAnchorIndependentOfProgressAndValidatedLikeProgress() = runBlocking {
        insertEntry("e1", body = "a\uD83D\uDE00b")
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e1", 0))
        val created = repository.createBook(spec(BookEntryRef("e1", 1))).success()

        assertEquals(
            ProgressSaveResult.Success,
            repository.saveProgress(created.bookId, BookProgress(0, 0, 1)),
        )
        assertEquals(
            ProgressSaveResult.Success,
            repository.saveBookmark(created.bookId, BookProgress(0, 1, 99)),
        )
        val bookmark = database.anchorDao().get(created.bookId, "BOOKMARK")!!
        assertEquals(0, bookmark.ordinal)
        assertEquals(1, bookmark.block)
        assertEquals(0, bookmark.offset16)
        val progress = database.anchorDao().get(created.bookId, "PROGRESS")!!
        assertEquals(0, progress.ordinal)
        assertEquals(0, progress.block)
        assertEquals(1, progress.offset16)
        val detail = repository.book(created.bookId)!!
        assertEquals(BookProgress(0, 0, 1), detail.progress)
        assertEquals(BookProgress(0, 1, 0), detail.bookmark)

        // Replacing the bookmark normalizes the surrogate boundary and never touches progress.
        assertEquals(
            ProgressSaveResult.Success,
            repository.saveBookmark(created.bookId, BookProgress(0, 0, 2)),
        )
        assertEquals(1, database.anchorDao().get(created.bookId, "BOOKMARK")!!.offset16)
        assertEquals(0, database.anchorDao().get(created.bookId, "BOOKMARK")!!.block)
        assertEquals(1, database.anchorDao().get(created.bookId, "PROGRESS")!!.offset16)

        assertEquals(
            ProgressSaveResult.Invalid,
            repository.saveBookmark(created.bookId, BookProgress(0, 2, 0)),
        )
        assertEquals(
            ProgressSaveResult.NotFound,
            repository.saveBookmark(created.bookId, BookProgress(9, 0, 0)),
        )
        assertEquals(
            ProgressSaveResult.NotFound,
            repository.saveBookmark("missing-book", BookProgress(0, 0, 0)),
        )

        assertEquals(
            ProgressSaveResult.Success,
            repository.clearBookmark(created.bookId),
        )
        assertNull(database.anchorDao().get(created.bookId, "BOOKMARK"))
        assertEquals(BookProgress(0, 0, 1), repository.book(created.bookId)!!.progress)
        assertNull(repository.book(created.bookId)!!.bookmark)
        assertEquals(ProgressSaveResult.Success, repository.clearBookmark(created.bookId))
    }
}
