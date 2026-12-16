package dev.localdiary.app.feature.editor

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorInputTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private val clock = MutableClock(
        instant = Instant.parse("2026-12-16T02:00:00Z"),
        zoneId = ZoneId.of("Asia/Shanghai"),
    )
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock) { "draft-ui" }
        compose.setContent {
            DiaryTheme {
                EditorRoute(
                    repository = repository,
                    clockProvider = clock,
                    entryId = null,
                    draftId = null,
                    initialDate = "2026-12-16",
                    onBack = {},
                    onSaved = {},
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editor_title").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun malformedDateStaysLocalToDialogAndNeverBlocksSavingText() {
        compose.onNodeWithTag("editor_date").performClick()
        compose.onNodeWithTag("metadata_input").performTextReplacement("2026-02-29")
        compose.onNodeWithText(compose.activity.getString(android.R.string.ok)).assertIsNotEnabled()
        compose.onNodeWithText(compose.activity.getString(android.R.string.cancel)).performClick()
        compose.onNodeWithTag("editor_body").performTextInput("保留正文")
        compose.waitUntil(5_000) {
            kotlinx.coroutines.runBlocking {
                repository.drafts().singleOrNull()?.let {
                    it.preview == "保留正文" && it.diaryDate.toString() == "2026-12-16"
                } == true
            }
        }
    }

    @Test
    fun chineseCompositionAndReplacementThroughInputConnection() {
        val body = compose.onNodeWithTag("editor_body")
        body.performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            val view = requireNotNull(compose.activity.currentFocus)
            val input = requireNotNull(view.onCreateInputConnection(android.view.inputmethod.EditorInfo()))
            input.setComposingText("shan", 1)
            input.setComposingText("shanxin", 1)
            input.commitText("山信", 1)
            input.commitText("。", 1)
            input.setSelection(0, 2)
            input.commitText("山间来信", 1)
            input.finishComposingText()
        }
        compose.waitForIdle()
        assertEquals("山间来信。", body.editableText())
        compose.waitUntil(5_000) {
            kotlinx.coroutines.runBlocking { repository.drafts().singleOrNull()?.preview == "山间来信。" }
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun titleRejectsWholeOverLimitEditWithoutTruncatingOrMovingCursor() {
        val title = compose.onNodeWithTag("editor_title")
        title.performClick()
        title.performTextInput("a".repeat(80))
        assertEquals("a".repeat(80), title.editableText())
        val selectionBefore = title.selection()

        title.performTextInput("b")
        assertEquals("a".repeat(80), title.editableText())
        assertEquals(selectionBefore, title.selection())
        compose.onNodeWithText("80 / 80 UTF-16").assertExists()
        compose.onNodeWithText("标题不能超过 80 个 UTF-16 单元").assertExists()
    }

    @Test
    fun bodyKeepsEmojiAndNewlinesAndRejectsWholeOverLimitEdit() {
        val body = compose.onNodeWithTag("editor_body")
        body.performClick()
        body.performTextInput("😀a\r\nb")
        assertEquals("😀a\nb", body.editableText())
        compose.onNodeWithText("4 字").assertExists()

        body.performTextInput("a".repeat(50_000 - body.editableText().length))
        assertEquals(50_000, body.editableText().length)
        val selectionBefore = body.selection()
        body.performTextInput("bc")
        assertEquals(50_000, body.editableText().length)
        assertEquals(selectionBefore, body.selection())
        compose.onNodeWithText("50000 / 50000 UTF-16").assertExists()
        compose.onNodeWithText("正文不能超过 50,000 个 UTF-16 单元").assertExists()
    }

    @Test
    fun emptyNewDraftCompleteShowsErrorUntilTextIsEntered() {
        compose.onNodeWithText("完成").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("请填写标题、正文或添加图片").assertExists()
        compose.onNodeWithText("0 字").assertExists()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.editableText(): String =
        fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.selection() =
        fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private class MutableClock(
        var instant: Instant,
        var zoneId: ZoneId,
    ) : ClockProvider {
        override fun now(): Instant = instant
        override fun zone(): ZoneId = zoneId
    }
}
