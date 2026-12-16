package dev.localdiary.app.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private val clock = MutableClock(
        instant = Instant.parse("2026-12-16T02:00:00Z"),
        zoneId = ZoneId.of("Asia/Shanghai"),
    )
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private var savedEntryId: String? = null
    private var savedCount = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock) { "flow-entry" }
    }

    private fun openEditor(entryId: String? = null) {
        compose.setContent {
            DiaryTheme {
                EditorRoute(
                    repository = repository,
                    clockProvider = clock,
                    entryId = entryId,
                    draftId = null,
                    initialDate = "2026-12-16",
                    onBack = {},
                    onSaved = {
                        savedEntryId = it
                        savedCount += 1
                    },
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editor_title").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun autosavedDraftCompletesIntoExactlyOneEntryAndNotifiesOnce() {
        openEditor()
        compose.onNodeWithTag("editor_title").performClick()
        compose.onNodeWithTag("editor_title").performTextInput("自动化标题")
        compose.onNodeWithTag("editor_body").performClick()
        compose.onNodeWithTag("editor_body").performTextInput("自动化正文")

        compose.waitUntil(8_000) {
            runBlocking {
                repository.drafts().any { it.title == "自动化标题" && it.preview == "自动化正文" }
            }
        }
        assertEquals(1, runBlocking { repository.drafts().size })

        compose.onNodeWithText("完成").performClick()
        compose.waitUntil(8_000) { savedEntryId != null }
        compose.waitForIdle()

        val entryId = savedEntryId!!
        val entry = runBlocking { repository.getEntry(entryId) }
        assertNotNull(entry)
        assertEquals("自动化标题", entry!!.title)
        assertEquals("自动化正文", entry.body)
        assertEquals(1, runBlocking { repository.timeline(null).size })
        assertEquals(0, runBlocking { repository.drafts().size })
        assertEquals(1, savedCount)
    }

    @Test
    fun conflictOffersSaveAsNewAndLeavesOriginalUntouched() {
        val originalId = runBlocking {
            (repository.createEntry(
                EntryDraftInput(
                    title = "原文",
                    body = "原正文",
                    diaryDate = LocalDate.of(2026, 12, 16),
                    minute = 600,
                    zoneId = "Asia/Shanghai",
                ),
            ) as SaveEntryResult.Success).entryId
        }
        openEditor(entryId = originalId)
        compose.onNodeWithTag("editor_title").performClick()
        compose.onNodeWithTag("editor_title").performTextInput("新")
        compose.waitUntil(8_000) {
            runBlocking { repository.drafts().any { it.title == "原文新" } }
        }
        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val external = runBlocking {
            repository.updateEntry(
                originalId,
                1L,
                EntryDraftInput(
                    title = "外部修改",
                    body = "外部正文",
                    diaryDate = LocalDate.of(2026, 12, 16),
                    minute = 600,
                    zoneId = "Asia/Shanghai",
                ),
            )
        }
        assertEquals(SaveEntryResult.Success(originalId, 2), external)

        compose.onNodeWithText("完成").performClick()
        compose.waitUntil(8_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("另存新篇"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("另存新篇").performClick()
        compose.waitUntil(8_000) { savedEntryId != null }

        val savedId = savedEntryId!!
        assertNotEquals(originalId, savedId)
        assertEquals("外部修改", runBlocking { repository.getEntry(originalId) }!!.title)
        assertEquals("外部正文", runBlocking { repository.getEntry(originalId) }!!.body)
        assertEquals("原文新", runBlocking { repository.getEntry(savedId) }!!.title)
        assertEquals(1, savedCount)
    }

    private class MutableClock(
        var instant: Instant,
        var zoneId: ZoneId,
    ) : ClockProvider {
        override fun now(): Instant = instant
        override fun zone(): ZoneId = zoneId
    }
}
