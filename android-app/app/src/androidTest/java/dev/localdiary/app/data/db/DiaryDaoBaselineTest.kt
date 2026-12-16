package dev.localdiary.app.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.data.db.dao.AnchorDao
import dev.localdiary.app.data.db.dao.AssetDao
import dev.localdiary.app.data.db.dao.BookDao
import dev.localdiary.app.data.db.dao.DocumentDao
import dev.localdiary.app.data.db.dao.DocumentImageDao
import dev.localdiary.app.data.db.dao.DocumentTagDao
import dev.localdiary.app.data.db.dao.MonthCount
import java.util.Locale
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
class DiaryDaoBaselineTest {
    private lateinit var database: DiaryDb
    private lateinit var books: BookDao
    private lateinit var documents: DocumentDao
    private lateinit var tags: DocumentTagDao
    private lateinit var assets: AssetDao
    private lateinit var images: DocumentImageDao
    private lateinit var anchors: AnchorDao

    @Before
    fun setUp() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        books = database.bookDao()
        documents = database.documentDao()
        tags = database.documentTagDao()
        assets = database.assetDao()
        images = database.documentImageDao()
        anchors = database.anchorDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun sameMinuteEntriesUseStableIdOrderAndDraftStaysOutOfTimeline() = runBlocking {
        documents.insertAll(
            listOf(
                testEntry(id = "entry-a", title = "A", body = "body A", favorite = true),
                testEntry(id = "entry-b", title = "B", body = "body B"),
            ),
        )
        documents.insert(testDraft(id = "draft-a", targetId = "entry-a"))

        val page = documents.timeline(null, null, null)

        assertEquals(listOf("entry-b", "entry-a"), page.map { it.id })
        assertEquals("B", page[0].title)
        assertFalse(page[0].favorite)
        assertEquals("A", page[1].title)
        assertTrue(page[1].favorite)
        assertEquals("body A", page[1].preview)
        assertEquals("CALM", page[1].mood)
        assertNull(page[1].thumb)
        assertTrue(page.none { it.id == "draft-a" })
        assertEquals(
            listOf(MonthCount("2026-12-16", 2)),
            documents.month("2026-12-01", "2027-01-01"),
        )
    }

    @Test
    fun timelinePaginatesSameMinuteEntriesWithoutGaps() = runBlocking {
        books.insert(testBook(id = "book-1"))
        documents.insertAll(
            (0 until 65).map { index ->
                testEntry(id = "entry-${String.format(Locale.US, "%03d", index)}")
            },
        )
        documents.insert(testDraft(id = "draft-000", targetId = "entry-000"))
        assertTrue(
            documents.chapter(
                chapterId = "chapter-1",
                bookId = "book-1",
                ordinal = 0,
                id = "entry-005",
                rev = 1,
                now = 2_000L,
            ) > 0,
        )
        documents.insert(testEntry(id = "trashed-1"))
        assertEquals(1, documents.trash(id = "trashed-1", rev = 1, now = 2_000L))

        val page1 = documents.timeline(null, null, null)
        assertEquals(30, page1.size)
        val last1 = page1.last()
        val page2 = documents.timeline(last1.diaryDate, last1.minute, last1.id)
        assertEquals(30, page2.size)
        val last2 = page2.last()
        val page3 = documents.timeline(last2.diaryDate, last2.minute, last2.id)
        assertEquals(5, page3.size)

        val allIds = (page1 + page2 + page3).map { it.id }
        val expectedIds = (64 downTo 0).map {
            "entry-${String.format(Locale.US, "%03d", it)}"
        }
        assertEquals(expectedIds, allIds)
        assertEquals(65, allIds.distinct().size)
        assertTrue(
            (page1 + page2 + page3).none {
                it.id == "draft-000" || it.id == "chapter-1" || it.id == "trashed-1"
            },
        )
        assertEquals(
            listOf(MonthCount("2026-12-16", 65)),
            documents.month("2026-12-01", "2027-01-01"),
        )
    }

    @Test
    fun searchUsesLiteralMatchingFiltersAndSkip() = runBlocking {
        documents.insertAll(
            listOf(
                testEntry(
                    id = "entry-1",
                    minute = 600,
                    title = "100% 完成",
                    body = "Alpha " + "b".repeat(120),
                    mood = "CALM",
                    place = "home",
                    favorite = true,
                ),
                testEntry(
                    id = "entry-2",
                    minute = 590,
                    title = "under_score",
                    body = "literal_value",
                    mood = "HAPPY",
                    place = "beijing",
                ),
                testEntry(
                    id = "entry-3",
                    diaryDate = "2026-12-15",
                    minute = 700,
                    title = "100 percent",
                    body = "no wildcard",
                    mood = "CALM",
                ),
            ),
        )
        tags.insertAll(
            listOf(
                testTag("entry-1", "work"),
                testTag("entry-1", "生活"),
                testTag("entry-2", "旅游"),
            ),
        )
        documents.insert(
            testDraft(
                id = "draft-1",
                targetId = "entry-1",
                title = "100% 完成",
                body = "Alpha beta",
            ),
        )
        documents.insert(
            testEntry(
                id = "trash-1",
                diaryDate = "2026-12-14",
                title = "100% 完成",
                body = "Alpha literal",
            ),
        )
        assertEquals(1, documents.trash(id = "trash-1", rev = 1, now = 2_000L))

        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "0%", skip = 0)),
        )
        assertEquals(
            listOf("entry-2"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "_", skip = 0)),
        )
        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "alpha", skip = 0)),
        )
        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "home", skip = 0)),
        )
        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "生活", skip = 0)),
        )
        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = true, tag = null, mood = null, q = "", skip = 0)),
        )
        assertEquals(
            listOf("entry-1"),
            searchIds(documents.search(onlyFav = false, tag = "work", mood = null, q = "", skip = 0)),
        )
        assertEquals(
            listOf("entry-2"),
            searchIds(documents.search(onlyFav = false, tag = "旅游", mood = null, q = "", skip = 0)),
        )
        assertEquals(
            listOf("entry-1", "entry-3"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = "CALM", q = "", skip = 0)),
        )
        assertEquals(
            listOf("entry-2", "entry-3"),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "", skip = 1)),
        )
        assertEquals(
            emptyList<String>(),
            searchIds(documents.search(onlyFav = false, tag = null, mood = null, q = "missing", skip = 0)),
        )
        assertEquals(
            emptyList<String>(),
            searchIds(documents.search(onlyFav = false, tag = "nope", mood = null, q = "", skip = 0)),
        )
        val prefixed = documents.search(
            onlyFav = false,
            tag = null,
            mood = null,
            q = "alpha",
            skip = 0,
        ).single()
        assertEquals(96, prefixed.preview.length)
        assertTrue(prefixed.preview.startsWith("Alpha "))
    }

    @Test
    fun trashRestorePurgeRespectRevisionsKindsAndDrafts() = runBlocking {
        documents.insertAll(
            listOf(testEntry(id = "entry-1"), testEntry(id = "entry-2")),
        )
        documents.insert(testDraft(id = "draft-2", targetId = "entry-2"))

        assertEquals(0, documents.trash(id = "entry-2", rev = 1, now = 2_000L))
        assertEquals(0, documents.trash(id = "draft-2", rev = 1, now = 2_000L))
        assertEquals(0, documents.trash(id = "entry-1", rev = 99, now = 2_000L))
        assertEquals(0, documents.restore(id = "entry-1", rev = 1, now = 2_000L))

        assertEquals(1, documents.trash(id = "entry-1", rev = 1, now = 2_000L))
        var entry = documents.getById("entry-1")!!
        assertEquals(2_000L, entry.deletedMs)
        assertEquals(2_000L, entry.updatedMs)
        assertEquals(2L, entry.revision)

        assertEquals(0, documents.restore(id = "entry-1", rev = 1, now = 3_000L))
        assertEquals(1, documents.restore(id = "entry-1", rev = 2, now = 3_000L))
        entry = documents.getById("entry-1")!!
        assertNull(entry.deletedMs)
        assertEquals(3_000L, entry.updatedMs)
        assertEquals(3L, entry.revision)

        assertEquals(0, documents.purge(id = "entry-1", rev = 3))
        assertEquals(0, documents.purge(id = "entry-2", rev = 1))
        assertEquals(0, documents.purge(id = "draft-2", rev = 1))

        assertEquals(1, documents.trash(id = "entry-1", rev = 3, now = 4_000L))
        entry = documents.getById("entry-1")!!
        assertEquals(4_000L, entry.deletedMs)
        assertEquals(4L, entry.revision)
        assertEquals(0, documents.purge(id = "entry-1", rev = 3))
        assertEquals(1, documents.purge(id = "entry-1", rev = 4))
        assertNull(documents.getById("entry-1"))

        assertEquals(0, documents.trash(id = "entry-2", rev = 1, now = 5_000L))
        assertNotNull(documents.getById("draft-2"))
    }

    @Test
    fun applyDraftIsRevisionGuardedAndUpdatesEntry() = runBlocking {
        documents.insert(
            testEntry(
                id = "entry-1",
                title = "old title",
                body = "old body",
                mood = "CALM",
                place = "old place",
            ),
        )
        documents.insert(
            testDraft(
                id = "draft-1",
                targetId = "entry-1",
                baseRevision = 1,
                title = "new title",
                body = "new body",
            ),
        )

        assertEquals(
            0,
            documents.applyDraft(
                id = "entry-1",
                date = "2026-12-17",
                minute = 700,
                zone = TEST_ZONE,
                title = "stale",
                body = "stale",
                mood = null,
                place = null,
                now = 4_000L,
                rev = 99,
            ),
        )
        assertEquals(
            1,
            documents.applyDraft(
                id = "entry-1",
                date = "2026-12-17",
                minute = 700,
                zone = TEST_ZONE,
                title = "new title",
                body = "new body",
                mood = "HAPPY",
                place = "new place",
                now = 5_000L,
                rev = 1,
            ),
        )

        val updated = documents.getById("entry-1")!!
        assertEquals("2026-12-17", updated.diaryDate)
        assertEquals(700, updated.minute)
        assertEquals("new title", updated.title)
        assertEquals("new body", updated.body)
        assertEquals("HAPPY", updated.mood)
        assertEquals("new place", updated.place)
        assertEquals(1_000L, updated.createdMs)
        assertEquals(5_000L, updated.updatedMs)
        assertEquals(2L, updated.revision)
        assertFalse(updated.favorite)
        assertNull(updated.deletedMs)

        assertEquals(
            0,
            documents.applyDraft(
                id = "entry-1",
                date = "2026-12-18",
                minute = 800,
                zone = TEST_ZONE,
                title = "bad",
                body = "bad",
                mood = null,
                place = null,
                now = 6_000L,
                rev = 1,
            ),
        )
        assertEquals("new title", documents.getById("entry-1")!!.title)
        assertEquals(
            0,
            documents.applyDraft(
                id = "draft-1",
                date = "2026-12-18",
                minute = 800,
                zone = TEST_ZONE,
                title = "bad",
                body = "bad",
                mood = null,
                place = null,
                now = 6_000L,
                rev = 1,
            ),
        )

        val visible = documents.timeline(null, null, null)
        assertEquals(listOf("entry-1"), visible.map { it.id })
        assertEquals("new title", visible.single().title)
        assertEquals(
            listOf(MonthCount("2026-12-17", 1)),
            documents.month("2026-12-01", "2027-01-01"),
        )

        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM document WHERE id='draft-1'",
        )
        assertEquals(1, documents.trash(id = "entry-1", rev = 2, now = 7_000L))
        val trashed = documents.getById("entry-1")!!
        assertEquals(3L, trashed.revision)
        assertNotNull(trashed.deletedMs)
        assertEquals(
            0,
            documents.applyDraft(
                id = "entry-1",
                date = "2026-12-19",
                minute = 900,
                zone = TEST_ZONE,
                title = "deleted",
                body = "deleted",
                mood = null,
                place = null,
                now = 8_000L,
                rev = 3,
            ),
        )
    }

    @Test
    fun chapterSnapshotCopiesTagsAndImagesAndSurvivesSourcePurge() = runBlocking {
        books.insert(testBook(id = "book-1", title = "山路"))
        documents.insert(
            testEntry(
                id = "entry-1",
                title = "原文",
                body = "原文内容",
                mood = "CALM",
                place = "home",
            ),
        )
        tags.insertAll(listOf(testTag("entry-1", "work"), testTag("entry-1", "生活")))
        assets.insert(testAsset(TEST_SHA))
        assets.insert(testAsset(TEST_SHA_2))
        images.insert(testImage("entry-1", 0, TEST_SHA))
        images.insert(testImage("entry-1", 1, TEST_SHA_2))
        documents.insert(testDraft(id = "draft-1", targetId = "entry-1"))

        assertTrue(
            documents.chapter(
                chapterId = "chapter-1",
                bookId = "book-1",
                ordinal = 0,
                id = "entry-1",
                rev = 1,
                now = 2_000L,
            ) > 0,
        )
        assertTrue(tags.copyTags("chapter-1", "entry-1") > 0)
        assertTrue(images.copyImages("chapter-1", "entry-1") > 0)
        anchors.insert(testAnchor("book-1", "PROGRESS", 0, block = 1, offset16 = 0))

        val chapter = documents.getById("chapter-1")!!
        assertEquals("CHAPTER", chapter.kind)
        assertEquals("book-1", chapter.bookId)
        assertEquals(0, chapter.ordinal)
        assertEquals("entry-1", chapter.sourceId)
        assertEquals("原文", chapter.title)
        assertEquals("原文内容", chapter.body)
        assertEquals("CALM", chapter.mood)
        assertEquals("home", chapter.place)
        assertFalse(chapter.favorite)
        assertEquals("2026-12-16", chapter.diaryDate)
        assertEquals(600, chapter.minute)
        assertEquals(TEST_ZONE, chapter.zoneId)
        assertEquals(2_000L, chapter.createdMs)
        assertEquals(2_000L, chapter.updatedMs)
        assertEquals(1L, chapter.revision)
        assertNull(chapter.draftOf)
        assertNull(chapter.baseRevision)
        assertNull(chapter.deletedMs)
        assertEquals(tags.tagsOf("entry-1"), tags.tagsOf("chapter-1"))
        assertEquals(
            images.imagesOf("entry-1").map { it.position to it.sha256 },
            images.imagesOf("chapter-1").map { it.position to it.sha256 },
        )
        assertEquals(emptyList<String>(), assets.orphanAssets())

        assertConstraint("FOREIGN KEY constraint failed") {
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM asset WHERE sha256='$TEST_SHA'",
            )
        }
        assertConstraint("FOREIGN KEY constraint failed") {
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM document WHERE id='entry-1'",
            )
        }
        assertEquals(0, documents.trash(id = "entry-1", rev = 1, now = 3_000L))

        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM document WHERE id='draft-1'",
        )
        assertEquals(1, documents.trash(id = "entry-1", rev = 1, now = 3_000L))
        assertEquals(1, documents.purge(id = "entry-1", rev = 2))
        assertNull(documents.getById("entry-1"))
        assertEquals(emptyList<String>(), tags.tagsOf("entry-1"))
        assertEquals(emptyList<String>(), images.imagesOf("entry-1"))

        assertNotNull(documents.getById("chapter-1"))
        assertEquals(listOf("work", "生活"), tags.tagsOf("chapter-1"))
        assertEquals(2, images.imagesOf("chapter-1").size)
        assertEquals(emptyList<String>(), assets.orphanAssets())
        assertEquals(1, anchors.get("book-1", "PROGRESS")?.block)

        database.openHelper.writableDatabase.execSQL("DELETE FROM book WHERE id='book-1'")
        assertNull(documents.getById("chapter-1"))
        assertEquals(emptyList<String>(), tags.tagsOf("chapter-1"))
        assertEquals(emptyList<String>(), images.imagesOf("chapter-1"))
        assertNull(anchors.get("book-1", "PROGRESS"))
        assertEquals(setOf(TEST_SHA, TEST_SHA_2), assets.orphanAssets().toSet())

        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM asset WHERE sha256='$TEST_SHA'",
        )
        assertNull(assets.getById(TEST_SHA))
    }

    @Test
    fun uniqueAndPrimaryKeyConstraintsRejectDuplicates() = runBlocking {
        books.insert(testBook(id = "book-1"))
        documents.insertAll(
            listOf(testEntry(id = "entry-1"), testEntry(id = "entry-2")),
        )

        assertConstraint("UNIQUE constraint failed: book.id") {
            books.insert(testBook(id = "book-1"))
        }
        assertConstraint("UNIQUE constraint failed: document.id") {
            documents.insert(testEntry(id = "entry-1"))
        }
        documents.insert(testDraft(id = "draft-1", targetId = "entry-1"))
        assertConstraint("UNIQUE constraint failed: document.draft_of") {
            documents.insert(testDraft(id = "draft-2", targetId = "entry-1"))
        }

        assertTrue(
            documents.chapter(
                chapterId = "chapter-1",
                bookId = "book-1",
                ordinal = 0,
                id = "entry-1",
                rev = 1,
                now = 2_000L,
            ) > 0,
        )
        assertConstraint("UNIQUE constraint failed: document.book_id, document.ordinal") {
            documents.chapter(
                chapterId = "chapter-2",
                bookId = "book-1",
                ordinal = 0,
                id = "entry-2",
                rev = 1,
                now = 2_000L,
            )
        }
        assertConstraint("UNIQUE constraint failed: document.book_id, document.source_id") {
            documents.chapter(
                chapterId = "chapter-3",
                bookId = "book-1",
                ordinal = 1,
                id = "entry-1",
                rev = 1,
                now = 2_000L,
            )
        }

        tags.insert(testTag("entry-1", "work"))
        assertConstraint("UNIQUE constraint failed: document_tag.document_id, document_tag.tag") {
            tags.insert(testTag("entry-1", "work"))
        }
        assets.insert(testAsset(TEST_SHA))
        assertConstraint("UNIQUE constraint failed: asset.sha256") {
            assets.insert(testAsset(TEST_SHA))
        }
        assets.insert(testAsset(TEST_SHA_2))
        images.insert(testImage("entry-1", 0, TEST_SHA))
        assertConstraint("UNIQUE constraint failed: document_image.document_id, document_image.position") {
            images.insert(testImage("entry-1", 0, TEST_SHA_2))
        }
        assertConstraint("UNIQUE constraint failed: document_image.document_id, document_image.sha256") {
            images.insert(testImage("entry-1", 1, TEST_SHA))
        }

        anchors.insert(testAnchor("book-1", "PROGRESS", 0))
        assertConstraint("UNIQUE constraint failed: anchor.book_id, anchor.kind") {
            anchors.insert(testAnchor("book-1", "PROGRESS", 0))
        }
        assertConstraint("FOREIGN KEY constraint failed") {
            anchors.insert(testAnchor("book-1", "BOOKMARK", ordinal = 5))
        }
        anchors.insert(testAnchor("book-1", "BOOKMARK", 0))
    }

    private fun searchIds(rows: List<dev.localdiary.app.data.db.dao.TimelineItem>): List<String> =
        rows.map { it.id }

    private suspend fun assertConstraint(expected: String, block: suspend () -> Unit) {
        val error = try {
            block()
            null
        } catch (throwable: Throwable) {
            throwable
        }
        assertNotNull("expected constraint failure containing '$expected'", error)
        val messages = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
        assertTrue(
            "expected constraint failure containing '$expected', got: $messages",
            messages.contains(expected, ignoreCase = true),
        )
    }
}
