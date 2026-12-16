package dev.localdiary.app.data.repo

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.data.db.*
import dev.localdiary.app.domain.model.*
import dev.localdiary.app.domain.model.TrashResult.*
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TrashRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
    private val repo = RoomDiaryRepository(db, SystemClockProvider())
    private val id = BASELINE_ENTRY_ID

    @After fun close() = db.close()

    @Test fun draftBlocksDeleteAndRestoredEntryKeepsAllFields() = runBlocking {
        insertValidBaseline(db)
        val original = repo.getEntry(id)!!
        assertEquals(HAS_DRAFT, repo.trash(id, 1))
        assertEquals(CHANGED, repo.trash(BASELINE_DRAFT_ID, 1))
        assertEquals(CHANGED, repo.trash(BASELINE_CHAPTER_ID, 1))
        assertEquals(original, repo.getEntry(id))
        assertEquals(BASELINE_DRAFT_ID, repo.drafts().single().id)
        assertEquals(DraftDiscardResult.Success, repo.discardDraft(BASELINE_DRAFT_ID, 1))
        assertEquals(CHANGED, repo.trash(id, 2))
        assertEquals(SUCCESS, repo.trash(id, 1))
        assertNull(repo.getEntry(id))
        assertEquals(TEST_SHA, repo.trashed(1).single().thumb)
        val deleted = repo.trashedEntry(id)!!
        assertEquals(original.copy(updatedMs = deleted.updatedMs, revision = 2), deleted)
        assertTrue(repo.timeline(null).isEmpty())
        val month = YearMonth.from(original.diaryDate)
        val query = EntryQuery("山路", true, "work", "CALM", "home", original.diaryDate)
        assertTrue(repo.month(month).isEmpty())
        assertTrue(repo.search(query, 0).isEmpty())
        assertTrue(repo.activeTags().isEmpty())
        assertTrue(repo.places().isEmpty())
        assertEquals(OpenDraftResult.NotFound, repo.openDraft(id, original.diaryDate))
        assertFalse(repo.setFavorite(id, 2, false))
        assertEquals(CHANGED, repo.restore(id, 1))
        assertEquals(SUCCESS, repo.restore(id, 2))
        val restored = repo.getEntry(id)!!
        assertEquals(original.copy(updatedMs = restored.updatedMs, revision = 3), restored)
        assertEquals(id, repo.search(query, 0).single().id)
        assertEquals(1, repo.month(month)[original.diaryDate])
        assertNull(repo.trashedEntry(id))
        assertEquals(CHANGED, repo.purge(repo.planPurge(id)))
    }

    @Test fun confirmationCannotBeReusedAfterRenameRestoreOrNewArrival() = runBlocking {
        insertValidBaseline(db)
        repo.discardDraft(BASELINE_DRAFT_ID, 1)
        assertEquals(SUCCESS, repo.trash(id, 1))
        val first = repo.planPurge(id)
        assertEquals(listOf(RetainedBook(BASELINE_BOOK_ID, "山路", 1, 1)), first.books)
        db.openHelper.writableDatabase.execSQL("UPDATE book SET title='秋山'")
        assertEquals(CHANGED, repo.purge(first))
        val second = repo.planPurge(id)
        assertEquals(SUCCESS, repo.restore(id, 2))
        assertEquals(SUCCESS, repo.trash(id, 3))
        assertEquals(CHANGED, repo.purge(second))
        val all = repo.planPurge(null)
        db.documentDao().insert(testEntry("later", deletedMs = 1000))
        assertEquals(CHANGED, repo.purge(all))
        val current = repo.planPurge(id)
        assertEquals(SUCCESS, repo.purge(current))
        assertEquals(CHANGED, repo.purge(current))
        assertEquals("later", repo.trashed(1).single().id)
        assertEquals("山路上的第一篇日记", db.documentDao().getById(BASELINE_CHAPTER_ID)!!.body)
        assertNotNull(db.anchorDao().get(BASELINE_BOOK_ID, "PROGRESS"))
    }

    @Test fun clearIncludesUnloadedPagesAndRollsBackOnFailure() = runBlocking {
        val dao = db.documentDao()
        dao.insertAll((100..164).map { testEntry("id-$it", deletedMs = 1000) })
        dao.insert(testEntry("active"))
        dao.insert(testDraft("draft", "active"))
        assertEquals((164 downTo 135).map { "id-$it" }, repo.trashed(30).map { it.id })
        val plan = repo.planPurge(null)
        assertEquals(65, plan.versions.size)
        val sql = db.openHelper.writableDatabase
        sql.execSQL("""CREATE TRIGGER fail_clear BEFORE DELETE ON document WHEN OLD.id='id-150'
            BEGIN SELECT RAISE(ABORT, 'test rollback'); END""")
        assertEquals(FAILED, repo.purge(plan))
        assertEquals(plan, repo.planPurge(null))
        sql.execSQL("DROP TRIGGER fail_clear")
        assertEquals(SUCCESS, repo.purge(plan))
        assertTrue(repo.trashed(1).isEmpty())
        assertEquals("active", repo.timeline(null).single().id)
        assertEquals("draft", repo.drafts().single().id)
    }
}
