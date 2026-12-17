package dev.localdiary.app.feature

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.data.db.*
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.theme.DiaryTheme
import kotlinx.coroutines.runBlocking
import org.junit.*

class TrashFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
    private val clock = SystemClockProvider()
    private val repository = RoomDiaryRepository(db, clock)

    @After fun close() = db.close()

    private fun start(draft: Boolean = false) {
        runBlocking {
            db.documentDao().insert(testEntry("source", title = "初雪", body = "白雪落在山间"))
            db.bookDao().insert(testBook("book", "山路"))
            db.documentDao().chapter("chapter", "book", 0, "source", 1, 1000)
            if (draft) db.documentDao().insert(testDraft("draft", "source"))
        }
        val sessions = EditorSessions()
        ui.setContent { DiaryTheme { DiaryNavHost(repository, clock, sessions, testBackupManager(context, db, clock, sessions), testTxtManager(context, clock, repository)) } }
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private fun tap(label: String) {
        waitFor(hasText(label))
        ui.onNodeWithText(label).performClick()
    }

    private fun icon(label: String) {
        waitFor(hasContentDescription(label))
        ui.onNodeWithContentDescription(label).performClick()
    }

    private fun move() {
        tap("初雪")
        icon("移入回收站")
        tap("确认移入")
    }

    @Test fun lastEntryCanBeRestoredAndPurgeRequiresBothConfirmations() {
        start()
        move()
        icon("回收站")
        tap("初雪")
        waitFor(hasText("白雪落在山间"))
        ui.onNodeWithText("编辑").assertDoesNotExist()
        tap("恢复日记")
        waitFor(hasText("回收站是空的"))
        icon("返回")
        move()
        icon("回收站")
        tap("永久删除")
        waitFor(hasText("山路"))
        tap("查看相关书籍")
        waitFor(hasText("第 1 章"))
        icon("返回")
        tap("继续删除")
        waitFor(hasText("确认永久删除"))
        tap(context.getString(android.R.string.cancel))
        Assert.assertNotNull(runBlocking { repository.trashedEntry("source") })
        tap("永久删除")
        tap("继续删除")
        tap("确认永久删除")
        waitFor(hasText("回收站是空的"))
        Assert.assertNull(runBlocking { repository.trashedEntry("source") })
        Assert.assertEquals("白雪落在山间", runBlocking { db.documentDao().getById("chapter")!!.body })
    }

    @Test fun personalPageClearsOnlyTrashAndDraftBlocksMove() {
        runBlocking { db.documentDao().insert(testEntry("old", deletedMs = 2000)) }
        start(draft = true)
        waitFor(hasText("初雪"))
        tap("我的")
        tap("回收站")
        tap("清空")
        waitFor(hasText("将永久删除全部 1 篇日记，包括尚未加载的日记。"))
        tap("继续删除")
        tap("确认永久删除")
        waitFor(hasText("回收站是空的"))
        icon("返回")
        tap("日记")
        move()
        waitFor(hasText("这篇日记还有编辑草稿"))
        tap("处理草稿")
        waitFor(hasText("继续上次的草稿？"))
        Assert.assertNotNull(runBlocking { repository.getEntry("source") })
        Assert.assertEquals("draft", runBlocking { repository.drafts().single().id })
    }
}
