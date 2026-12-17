package dev.localdiary.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testAsset
import dev.localdiary.app.data.db.testDraft
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.db.testImage
import dev.localdiary.app.data.db.testTag
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.files.digest
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookCursor
import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookPickQuery
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookUpdateResult
import dev.localdiary.app.domain.model.BookValidationError
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: DiaryDb
    private var nextId = 0

    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-17T02:00:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }

    private lateinit var repository: RoomDiaryRepository
    private val tempRoots = mutableListOf<File>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock, idGenerator = { "new-${nextId++}" })
    }

    @After
    fun tearDown() {
        database.close()
        tempRoots.forEach { it.deleteRecursively() }
    }

    private fun insertEntry(
        id: String,
        date: String = "2026-12-16",
        minute: Int = 600,
        title: String = "title-$id",
        body: String = "body-$id",
        favorite: Boolean = false,
        deletedMs: Long? = null,
    ) {
        runBlocking {
            database.documentDao().insert(
                testEntry(id, diaryDate = date, minute = minute, title = title, body = body,
                    favorite = favorite, deletedMs = deletedMs),
            )
        }
    }

    private fun spec(vararg refs: BookEntryRef) = BookSpec(
        title = " 山路 ",
        cover = BookRules.COVER_CLOTH_GREEN,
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
    fun createBookCopiesOrderedSnapshotsTagsAndImagesWithoutTouchingEntries() = runBlocking {
        insertEntry("e2", date = "2026-12-15", minute = 600, title = "第一", body = "山脚", favorite = true)
        insertEntry("e1", date = "2026-12-16", minute = 700, title = "第二", body = "山顶")
        database.documentTagDao().insertAll(
            listOf(testTag("e2", "旅行"), testTag("e2", "家"), testTag("e1", "旅行")),
        )
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e2", 0))

        val result = repository.createBook(
            spec(BookEntryRef("e1", 1), BookEntryRef("e2", 1)),
        )
        val created = result.success()
        assertEquals(0, database.bookDao().getAll().size - 1)
        val detail = repository.book(created.bookId)!!
        assertEquals("山路", detail.summary.title)
        assertEquals(BookRules.COVER_CLOTH_GREEN, detail.summary.cover)
        assertEquals(2, detail.summary.chapterCount)
        assertEquals(1, detail.summary.imageCount)
        assertEquals(listOf("e1", "e2"), detail.chapters.map { it.sourceId })
        assertEquals(listOf(0, 1), detail.chapters.map { it.ordinal })
        assertEquals(listOf("第二", "第一"), detail.chapters.map { it.title })
        val first = database.documentDao().getById(detail.chapters[0].id)!!
        val second = database.documentDao().getById(detail.chapters[1].id)!!
        assertEquals("CHAPTER", first.kind)
        assertEquals("山顶", first.body)
        assertFalse(first.favorite)
        assertEquals("e1", first.sourceId)
        assertEquals("山脚", second.body)
        assertEquals(setOf("旅行"), database.documentTagDao().tagsOf(first.id).toSet())
        assertEquals(setOf("旅行", "家"), database.documentTagDao().tagsOf(second.id).toSet())
        assertEquals(listOf("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
            database.documentImageDao().imagesOf(second.id).map { it.sha256 })
        assertEquals("e1", repository.getEntry("e1")!!.id)
        assertTrue(repository.getEntry("e2")!!.favorite)
        assertEquals(1L, repository.getEntry("e2")!!.revision)
    }

    @Test
    fun createBookRejectsChangedDeletedAndDraftSourcesWithoutWriting() = runBlocking {
        insertEntry("e1")
        insertEntry("e2", deletedMs = 5_000L)
        database.documentDao().insert(testDraft("d1", "e1"))
        val stale = repository.createBook(spec(BookEntryRef("e1", 2)))
        assertEquals(BookCreateResult.Invalid(BookValidationError.EntriesChanged(listOf("e1"))), stale)
        val deleted = repository.createBook(spec(BookEntryRef("e2", 1)))
        assertEquals(BookCreateResult.Invalid(BookValidationError.EntriesChanged(listOf("e2"))), deleted)
        val draft = repository.createBook(spec(BookEntryRef("d1", 1)))
        assertEquals(BookCreateResult.Invalid(BookValidationError.EntriesChanged(listOf("d1"))), draft)
        assertTrue(repository.books().isEmpty())
    }

    @Test
    fun bookCandidatesPaginateInStableOrderAndRespectFiltersAfterCursor() = runBlocking {
        insertEntry("a", date = "2026-12-15", minute = 600)
        insertEntry("b", date = "2026-12-15", minute = 600)
        insertEntry("c", date = "2026-12-16", minute = 500)
        insertEntry("d", date = "2026-12-16", minute = 900)
        insertEntry("x", date = "2026-12-15", deletedMs = 4_000L)
        database.documentDao().insert(testDraft("draft", "a"))
        database.documentTagDao().insertAll(
            listOf(testTag("a", "旅行"), testTag("d", "旅行")),
        )

        val first = repository.bookCandidates(BookPickQuery(), null, 2)
        assertEquals(listOf("a", "b"), first.items.map { it.entryId })
        assertEquals(BookCursor(LocalDate.of(2026, 12, 15), 600, "b"), first.next)
        val second = repository.bookCandidates(BookPickQuery(), first.next, 2)
        assertEquals(listOf("c", "d"), second.items.map { it.entryId })
        assertNull(second.next)

        val tagged = repository.bookCandidates(
            BookPickQuery(tag = "旅行"),
            BookCursor(LocalDate.of(2026, 12, 15), 600, "a"),
            10,
        )
        assertEquals(listOf("d"), tagged.items.map { it.entryId })

        val ranged = repository.bookCandidates(
            BookPickQuery(from = LocalDate.of(2026, 12, 16), to = LocalDate.of(2026, 12, 16)),
            BookCursor(LocalDate.of(2026, 12, 16), 500, "c"),
            10,
        )
        assertEquals(listOf("d"), ranged.items.map { it.entryId })
    }

    @Test
    fun renameAndDeleteBookLeaveSourceEntriesAndSharedImagesIntact() = runBlocking {
        insertEntry("e1")
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e1", 0))
        val created = repository.createBook(spec(BookEntryRef("e1", 1))).success()

        assertEquals(BookUpdateResult.Success, repository.renameBook(created.bookId, " 远行 "))
        assertEquals("远行", database.bookDao().getById(created.bookId)!!.title)
        assertEquals(
            BookUpdateResult.Invalid(BookValidationError.InvalidTitle),
            repository.renameBook(created.bookId, " "),
        )
        assertEquals(BookUpdateResult.NotFound, repository.renameBook("missing", "新名"))

        val chapterId = database.documentDao().chapters(created.bookId).single().id
        assertEquals(BookUpdateResult.Success, repository.deleteBook(created.bookId))
        assertNull(repository.book(created.bookId))
        assertNull(database.documentDao().getById(chapterId))
        assertNotNull(repository.getEntry("e1"))
        assertEquals(listOf("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
            database.documentImageDao().imagesOf("e1").map { it.sha256 })
        assertEquals(BookUpdateResult.NotFound, repository.deleteBook(created.bookId))
        assertTrue(repository.books().isEmpty())
    }

    @Test
    fun createBookRejectsMissingImageWhenStoreIsPresent() = runBlocking {
        val root = File(context.cacheDir, "book-test-${UUID.randomUUID()}").apply { mkdirs() }
        tempRoots += root
        val withStore = RoomDiaryRepository(database, clock, store = AssetStore(root, root),
            idGenerator = { "new-${nextId++}" })
        insertEntry("e1")
        database.assetDao().insert(testAsset())
        database.documentImageDao().insert(testImage("e1", 0))
        val result = withStore.createBook(spec(BookEntryRef("e1", 1)))
        assertEquals(BookCreateResult.Invalid(BookValidationError.ImageMissing(listOf("e1"))), result)
        assertTrue(withStore.books().isEmpty())
    }

    @Test
    fun deletingOneCopyKeepsSharedImageAndDeletingLastCopyReclaimsIt() = runBlocking {
        val root = File(context.cacheDir, "book-test-${UUID.randomUUID()}").apply { mkdirs() }
        tempRoots += root
        val store = AssetStore(root, root)
        val withStore = RoomDiaryRepository(database, clock, store = store,
            idGenerator = { "new-${nextId++}" })
        val bytes = "book-image-content".toByteArray()
        val hash = File(root, "source.bin").apply { writeBytes(bytes) }.digest()
        val asset = testAsset(sha256 = hash, bytes = bytes.size.toLong())
        database.assetDao().insert(asset)
        insertEntry("e1")
        database.documentImageDao().insert(testImage("e1", 0, hash))
        store.original(hash).parentFile!!.mkdirs()
        store.original(hash).writeBytes(bytes)

        val created = withStore.createBook(spec(BookEntryRef("e1", 1))).success()
        assertEquals(dev.localdiary.app.domain.model.TrashResult.SUCCESS, withStore.trash("e1", 1))
        val purged = withStore.purge(withStore.planPurge("e1"))
        assertEquals(dev.localdiary.app.domain.model.TrashResult.SUCCESS, purged)
        assertTrue(store.original(hash).isFile)

        assertEquals(BookUpdateResult.Success, withStore.deleteBook(created.bookId))
        assertFalse(store.original(hash).isFile)
        assertNull(database.assetDao().getById(hash))
    }
}
