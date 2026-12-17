package dev.localdiary.app.feature.book

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.feature.testBackupManager
import dev.localdiary.app.feature.testTxtManager
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class BookUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private lateinit var clock: ClockProvider
    private lateinit var sessions: EditorSessions
    private var nextId = 0

    @Before
    fun start() {
        clock = object : ClockProvider {
            override fun now() = Instant.parse("2026-12-17T02:00:00Z")
            override fun zone() = ZoneId.of("Asia/Shanghai")
        }
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(db, clock, idGenerator = { "book-${nextId++}" })
        sessions = EditorSessions()
    }

    private fun launchUi() {
        ui.setContent {
            DiaryTheme {
                DiaryNavHost(
                    repository,
                    clock,
                    sessions,
                    testBackupManager(context, db, clock, sessions),
                    testTxtManager(context, clock, repository),
                )
            }
        }
    }

    @After
    fun finish() = db.close()

    private fun waitFor(matcher: SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private fun waitAny(matcher: SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tap(label: String) {
        waitFor(hasText(label))
        ui.onNodeWithText(label).performClick()
    }

    private fun createAndInteract() {
        runBlocking {
            db.documentDao().insert(
                testEntry("e1", diaryDate = "2026-12-16", title = "第一篇", body = "后一天"),
            )
            db.documentDao().insert(
                testEntry("e2", diaryDate = "2026-12-15", title = "第二篇", body = "前一天"),
            )
        }
        launchUi()
        waitAny(hasText("第一篇"))
        tap("书架")
        waitFor(hasText("书架还是空的"))
        tap("制作第一本书")
        waitFor(hasTestTag("book_title_input"))
        ui.onNodeWithTag("book_title_input").performTextInput("山路")
        ui.onNodeWithTag("book_cover_CLOTH_GREEN").performClick()

        val list = ui.onNodeWithTag("book_create_list")
        list.performScrollToNode(hasTestTag("book_candidate_e1"))
        ui.onNodeWithTag("book_candidate_e1").performClick()
        list.performScrollToNode(hasTestTag("book_candidate_e2"))
        ui.onNodeWithTag("book_candidate_e2").performClick()
        waitFor(hasTestTag("book_selected_e1"))
        waitFor(hasTestTag("book_selected_e2"))

        list.performScrollToNode(hasTestTag("book_down_e2"))
        ui.onNodeWithTag("book_down_e2").performClick()
        ui.onNodeWithTag("book_submit").performClick()

        waitFor(hasTestTag("book_detail"))
        waitFor(hasText("第 1 章"))
        waitFor(hasText("第 2 章"))
        ui.onNodeWithTag("book_detail").performScrollToNode(hasText("第一篇"))
        ui.onNodeWithTag("book_detail").performScrollToNode(hasText("第二篇"))

        ui.onNodeWithTag("book_rename").performClick()
        waitFor(hasTestTag("book_rename_input"))
        ui.onNodeWithTag("book_rename_input").performTextReplacement("远行")
        ui.onNodeWithTag("book_rename_confirm").performClick()
        waitAny(hasText("远行"))

        ui.onNodeWithTag("book_delete").performClick()
        waitFor(hasTestTag("book_delete_confirm"))
        ui.onNodeWithTag("book_delete_confirm").performClick()
        waitFor(hasText("书架还是空的"))
        tap("日记")
        waitFor(hasText("第一篇"))
        assertTrue(runBlocking { repository.getEntry("e1") != null && repository.getEntry("e2") != null })
        assertTrue(runBlocking { repository.books().isEmpty() })
    }

    @Test
    fun shelfCreatesOrderedBookRenamesAndDeletesWithoutTouchingEntries() {
        createAndInteract()
    }

    @Test
    fun detailIncomeButtonPrefillsPicker() {
        runBlocking {
            db.documentDao().insert(
                testEntry("e1", diaryDate = "2026-12-16", title = "孤篇", body = "正文"),
            )
        }
        launchUi()
        waitAny(hasText("孤篇"))
        tap("孤篇")
        waitFor(hasText("编辑"))
        ui.onNodeWithContentDescription("收入新书").performClick()
        waitFor(hasTestTag("book_title_input"))
        ui.waitUntil(10000) {
            ui.onAllNodes(hasTestTag("book_selected_e1")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
