package dev.localdiary.app.feature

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
import dev.localdiary.app.domain.model.EntryQuery
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.*

class ReviewFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository

    @Before fun start() {
        val clock = object : ClockProvider {
            override fun now() = Instant.parse("2028-03-01T02:00:00Z")
            override fun zone() = ZoneId.of("Asia/Shanghai")
        }
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(db, clock)
        runBlocking {
            db.documentDao().insertAll((100..164).map {
                testEntry("id-$it", diaryDate = "2028-03-01", title = "渡口$it", body = "春风")
            })
        }
        val sessions = EditorSessions()
        ui.setContent { DiaryTheme { DiaryNavHost(repository, clock, sessions, testBackupManager(context, db, clock, sessions), testTxtManager(context, clock, repository)) } }
        waitFor(hasText("渡口164"))
    }

    @After fun finish() { db.close() }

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

    @Test fun leapDayPrefillMetadataFavoriteAndReturnToSelectedDay() {
        tap("日历")
        repeat(3) { icon("上个月") }
        waitFor(hasText("2027 年 12 月"))
        repeat(2) { icon("下个月") }
        waitFor(hasContentDescription("2028-02-29，0 篇日记"))
        icon("2028-02-29，0 篇日记")
        tap("写这一天")
        waitFor(hasTestTag("editor_title"))
        ui.onNodeWithTag("editor_title").performTextInput("闰日")
        val ok = context.getString(android.R.string.ok)
        ui.onNodeWithTag("edit_mood").performClick()
        ui.onNodeWithTag("mood_HAPPY").performClick()
        tap(ok)
        ui.onNodeWithTag("edit_place").performClick()
        waitFor(hasTestTag("input_place"))
        ui.onNodeWithTag("input_place").performTextInput(" 湖边 ")
        tap(ok)
        ui.onNodeWithTag("edit_tags").performClick()
        waitFor(hasTestTag("input_tags"))
        ui.onNodeWithTag("input_tags").performTextInput("#旅行")
        tap(ok)
        tap("完成")
        waitFor(hasText("#旅行"))
        icon("收藏日记")
        waitFor(hasContentDescription("取消收藏"))
        val result = runBlocking {
            repository.search(EntryQuery("闰日", true, "旅行", "HAPPY", "湖边"), 0).single()
        }
        Assert.assertEquals("2028-02-29", result.diaryDate.toString())
        icon("返回")
        waitFor(hasContentDescription("2028-02-29，1 篇日记"))
        tap("我的")
        tap("日历")
        waitFor(hasText("2028-02-29"))
        tap("日记")
        icon("搜索")
        tap("收藏")
        tap("心情")
        tap("开心")
        tap("标签")
        tap("旅行")
        tap("地点")
        tap("湖边")
        waitFor(hasText("闰日"))
        tap("闰日")
        icon("取消收藏")
        waitFor(hasContentDescription("收藏日记"))
        icon("返回")
        waitFor(hasText("没有找到相关日记"))
    }

    @Test fun searchKeepsKeywordAndSecondPageAfterEditingThenClearsEmptyFilter() {
        icon("搜索")
        waitFor(hasTestTag("search_input"))
        ui.onNodeWithTag("search_input").performTextInput("渡口")
        waitFor(hasText("渡口164"))
        val list = ui.onNodeWithTag("review_list")
        list.performScrollToIndex(29)
        ui.waitUntil(10000) {
            runCatching { list.performScrollToIndex(42) }.isSuccess &&
                ui.onAllNodesWithText("渡口122").fetchSemanticsNodes().isNotEmpty()
        }
        tap("渡口122")
        tap("编辑")
        waitFor(hasTestTag("editor_title"))
        ui.onNodeWithTag("editor_title").performTextReplacement("渡口新记")
        tap("完成")
        waitFor(hasText("编辑"))
        icon("返回")
        waitFor(hasText("渡口新记"))
        ui.onNodeWithTag("search_input").assertTextContains("渡口")
        ui.onNodeWithText("渡口新记").assertIsDisplayed()
        tap("收藏")
        waitFor(hasText("没有找到相关日记"))
        ui.onAllNodesWithText("清空筛选").onLast().performClick()
        waitFor(hasText("渡口164"))
    }
}
