package dev.localdiary.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomDiaryRepositoryTest {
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

    private fun id(): String = String.format(Locale.US, "entry-%03d", nextId++)

    private fun draft(
        title: String = "标题",
        body: String = "正文",
        date: LocalDate = LocalDate.of(2026, 12, 16),
        minute: Int = 600,
        zone: String = "Asia/Shanghai",
    ) = EntryDraftInput(title, body, date, minute, zone)

    @Test
    fun timelinePaginatesSixtyFiveSameMinuteEntriesWithoutGaps() = runBlocking {
        repeat(65) { index ->
            val result = repository.createEntry(
                draft(title = "标题-$index", body = "正文-$index"),
            )
            assertTrue(result is SaveEntryResult.Success)
        }

        val page1 = repository.timeline(null)
        val page2 = repository.timeline(page1.last().toCursor())
        val page3 = repository.timeline(page2.last().toCursor())
        val page4 = repository.timeline(page3.last().toCursor())
        val all = page1 + page2 + page3

        assertEquals(listOf(30, 30, 5), listOf(page1.size, page2.size, page3.size))
        assertEquals(65, all.map { it.id }.distinct().size)
        assertEquals((64 downTo 0).map { "entry-${String.format(Locale.US, "%03d", it)}" }, all.map { it.id })
        assertTrue(page4.isEmpty())
        assertEquals("标题-64", all.first().title)
    }

    @Test
    fun createEntryRejectsInvalidInputWithoutWriting() = runBlocking {
        val tooLongTitle = repository.createEntry(draft(title = "a".repeat(81)))
        assertEquals(
            SaveEntryResult.Invalid(
                EntryValidationError.TooLong(EntryField.TITLE, 80),
            ),
            tooLongTitle,
        )
        val tooLongBody = repository.createEntry(draft(body = "字".repeat(50_001)))
        assertEquals(
            SaveEntryResult.Invalid(
                EntryValidationError.TooLong(EntryField.BODY, 50_000),
            ),
            tooLongBody,
        )
        val empty = repository.createEntry(draft(title = " ", body = "\n\t"))
        assertEquals(SaveEntryResult.Invalid(EntryValidationError.Empty), empty)
        assertTrue(repository.timeline(null).isEmpty())
    }

    @Test
    fun updateEntryKeepsOrderAndRespectsRevision() = runBlocking {
        repository.createEntry(draft(title = "A"))
        repository.createEntry(draft(title = "B"))
        repository.createEntry(draft(title = "C"))
        val beforeUpdate = repository.timeline(null)
        val middle = beforeUpdate[1]
        val oldUpdatedMs = repository.getEntry(middle.id)!!.updatedMs

        clock.instant = clock.instant.plusSeconds(5)
        val updated = repository.updateEntry(
            id = middle.id,
            expectedRevision = 1,
            draft = draft(title = "B2", body = "改过的正文"),
        )
        assertEquals(SaveEntryResult.Success(middle.id, 2), updated)
        val afterUpdate = repository.timeline(null)
        assertEquals(listOf("entry-002", "entry-001", "entry-000"), afterUpdate.map { it.id })
        assertEquals("B2", afterUpdate[1].title)

        val entry = repository.getEntry(middle.id)!!
        assertEquals("B2", entry.title)
        assertEquals("改过的正文", entry.body)
        assertEquals(2L, entry.revision)
        assertEquals(oldUpdatedMs + 5_000, entry.updatedMs)

        val stale = repository.updateEntry(
            id = middle.id,
            expectedRevision = 1,
            draft = draft(title = "旧版本覆盖"),
        )
        assertEquals(SaveEntryResult.StaleRevision, stale)
        assertEquals("B2", repository.getEntry(middle.id)!!.title)
        assertEquals(
            SaveEntryResult.NotFound,
            repository.updateEntry("missing", 1, draft(title = "不存在")),
        )
    }

    @Test
    fun leapDayAndStoredZoneSurviveClockTimezoneChange() = runBlocking {
        val leapId = (repository.createEntry(
            draft(
                title = "闰日",
                date = LocalDate.of(2028, 2, 29),
                zone = "Asia/Shanghai",
            ),
        ) as SaveEntryResult.Success).entryId
        repository.createEntry(
            draft(
                title = "元旦",
                date = LocalDate.of(2028, 1, 1),
                zone = "America/Los_Angeles",
            ),
        )
        repository.createEntry(
            draft(
                title = "跨年前一天",
                date = LocalDate.of(2027, 12, 31),
                zone = "Asia/Shanghai",
            ),
        )

        clock.instant = Instant.parse("2028-02-28T23:30:00Z")
        clock.zoneId = ZoneId.of("America/Los_Angeles")
        val leapEntry = repository.getEntry(leapId)!!
        assertEquals(LocalDate.of(2028, 2, 29), leapEntry.diaryDate)
        assertEquals("Asia/Shanghai", leapEntry.zoneId)
        assertEquals(
            listOf("闰日", "元旦", "跨年前一天"),
            repository.timeline(null).map { it.title },
        )
    }

    @Test
    fun entrySurvivesDiskDatabaseReopen() = runBlocking {
        val dbName = "t04-persistence-${UUID.randomUUID()}.db"
        val diskClock = MutableClock(
            instant = Instant.parse("2026-12-16T02:00:00Z"),
            zoneId = ZoneId.of("Asia/Shanghai"),
        )
        var diskDb: DiaryDb? = null
        try {
            diskDb = Room.databaseBuilder(context, DiaryDb::class.java, dbName).build()
            val first = RoomDiaryRepository(diskDb!!, diskClock) { "disk-entry-1" }
            val saved = first.createEntry(draft(title = "重启仍在", body = "磁盘持久化"))
            assertEquals(SaveEntryResult.Success("disk-entry-1", 1), saved)
            diskDb.close()

            diskDb = Room.databaseBuilder(context, DiaryDb::class.java, dbName).build()
            val reopened = RoomDiaryRepository(diskDb!!, diskClock) { "unused" }
            assertEquals("重启仍在", reopened.getEntry("disk-entry-1")!!.title)
            assertEquals(listOf("disk-entry-1"), reopened.timeline(null).map { it.id })
        } finally {
            diskDb?.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun dev.localdiary.app.domain.model.EntrySummary.toCursor() =
        TimelineCursor(diaryDate, minute, id)

    private class MutableClock(
        var instant: Instant,
        var zoneId: ZoneId,
    ) : ClockProvider {
        override fun now(): Instant = instant
        override fun zone(): ZoneId = zoneId
    }
}
