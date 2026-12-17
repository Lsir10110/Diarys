package dev.localdiary.app.feature.reader

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testAsset
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.db.testImage
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.MemoryReaderPreferences
import dev.localdiary.app.data.reader.ReaderFontScale
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.feature.testBackupManager
import dev.localdiary.app.feature.testTxtManager
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.components.LocalAssetStore
import dev.localdiary.app.ui.theme.DiaryTheme
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ReaderUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private lateinit var clock: ClockProvider
    private lateinit var sessions: EditorSessions
    private val prefs = MemoryReaderPreferences()
    private var nextId = 0
    private var bookId = ""
    private val tempRoots = mutableListOf<File>()

    @Before
    fun start() {
        clock = object : ClockProvider {
            override fun now() = Instant.parse("2026-12-17T02:00:00Z")
            override fun zone() = ZoneId.of("Asia/Shanghai")
        }
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(db, clock, idGenerator = { "reader-${nextId++}" })
        sessions = EditorSessions()
    }

    @After
    fun finish() {
        db.close()
        tempRoots.forEach { it.deleteRecursively() }
    }

    private fun launchUi(store: AssetStore? = null) {
        val root = File(context.cacheDir, "reader-test-${UUID.randomUUID()}").apply { mkdirs() }
        tempRoots += root
        val realStore = store ?: AssetStore(root, root)
        ui.setContent {
            CompositionLocalProvider(LocalAssetStore provides realStore) {
                DiaryTheme {
                    DiaryNavHost(
                        repository = repository,
                        clockProvider = clock,
                        sessions = sessions,
                        backupManager = testBackupManager(context, db, clock, sessions),
                        txtManager = testTxtManager(context, clock, repository),
                        readerPreferences = prefs,
                        assetStore = realStore,
                    )
                }
            }
        }
    }

    private fun waitFor(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private fun waitAny(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitProgress(prefix: String) {
        ui.waitUntil(10000) {
            ui.onAllNodes(hasTestTag("reader_progress_line") and hasText(prefix, substring = true))
                .fetchSemanticsNodes().size == 1
        }
    }

    private fun tapRight() {
        ui.onNodeWithTag("reader").performTouchInput { click(Offset(width * 0.9f, centerY)) }
        ui.waitForIdle()
    }

    private fun dragReader(dxFraction: Float, steps: Int = 12, stepMs: Long = 80) {
        ui.onNodeWithTag("reader").performTouchInput {
            val start = Offset(width / 2f, centerY)
            val dx = width * dxFraction
            down(start)
            for (i in 1..steps) {
                moveTo(start + Offset(dx * i / steps, 0f), delayMillis = stepMs)
            }
            up()
        }
        ui.waitForIdle()
    }

    private fun createBook(title: String, vararg entryIds: String): String = runBlocking {
        val entries = entryIds.map { id -> BookEntryRef(id, repository.getEntry(id)!!.revision) }
        when (val result = repository.createBook(BookSpec(title, BookRules.COVER_CLOTH, entries))) {
            is BookCreateResult.Success -> result.bookId
            else -> error("createBook failed: $result")
        }
    }

    private fun openBook(title: String) {
        waitAny(hasText("书架"))
        ui.onNodeWithText("书架").performClick()
        waitFor(hasText(title))
        ui.onNodeWithText(title).performClick()
        waitFor(hasTestTag("book_detail"))
    }

    private fun progressAnchor() = runBlocking { db.anchorDao().get(bookId, "PROGRESS") }

    @Test
    fun readerStartsAtCoverTurnsPagesKeepsAnchorAndContinuesAtProgress() {
        val longBody = (1..200).joinToString("\n") { "第${it}行" }
        runBlocking {
            db.documentDao().insert(testEntry("e1", diaryDate = "2026-12-16", title = "长篇", body = longBody))
            db.documentDao().insert(testEntry("e2", diaryDate = "2026-12-15", title = "短篇", body = "第二篇正文"))
        }
        bookId = createBook("大书", "e1", "e2")
        launchUi()
        openBook("大书")

        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        waitProgress("封面")

        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/2 篇 · 本篇第 1/")
        assertTrue(ui.onAllNodes(hasTestTag("reader_start")).fetchSemanticsNodes().isEmpty())

        tapRight()
        waitProgress("第 1/2 篇 · 本篇第 2/")
        val afterFirstTurn = progressAnchor()
        assertNotNull(afterFirstTurn)
        assertEquals(0, afterFirstTurn!!.ordinal)
        assertEquals(0, afterFirstTurn.block)
        assertTrue(afterFirstTurn.offset16 > 0)

        ui.onNodeWithTag("reader_font").performClick()
        ui.waitUntil(10000) { runBlocking { prefs.fontScale.first() } == ReaderFontScale.LARGE }
        ui.waitForIdle()
        waitProgress("第 1/2 篇")
        val afterFont = progressAnchor()
        assertNotNull(afterFont)
        assertEquals(afterFirstTurn.ordinal, afterFont!!.ordinal)
        assertEquals(afterFirstTurn.block, afterFont.block)
        assertEquals(afterFirstTurn.offset16, afterFont.offset16)

        ui.onNodeWithTag("reader_toc").performClick()
        waitFor(hasTestTag("reader_toc_item_1"))
        ui.onNodeWithTag("reader_toc_item_1").performClick()
        waitProgress("第 2/2 篇 · 本篇第 1/")
        ui.waitUntil(10000) { progressAnchor()?.ordinal == 1 }
        val chapterTwo = progressAnchor()!!
        assertEquals(0, chapterTwo.block)
        assertEquals(0, chapterTwo.offset16)

        tapRight()
        waitFor(hasTestTag("reader_end_back"))
        ui.onNodeWithTag("reader_end_back").performClick()
        waitFor(hasText("上次读到第 2 章"))
        waitFor(hasText("继续阅读"))

        ui.onNodeWithTag("book_read").performClick()
        waitProgress("第 2/2 篇 · 本篇第 1/")
        assertTrue(ui.onAllNodes(hasTestTag("reader_start")).fetchSemanticsNodes().isEmpty())

        ui.onNodeWithTag("reader_back").performClick()
        waitFor(hasTestTag("book_detail"))
        ui.onNodeWithTag("book_detail").performScrollToNode(hasTestTag("book_chapter_0"))
        ui.onNodeWithTag("book_chapter_0").performClick()
        waitProgress("第 1/2 篇 · 本篇第 1/")
    }

    @Test
    fun readerShowsMissingImagePlaceholderOnItsOwnPage() {
        runBlocking {
            db.documentDao().insert(
                testEntry("e1", diaryDate = "2026-12-16", title = "图册", body = "图文的正文"),
            )
            db.assetDao().insert(testAsset())
            db.documentImageDao().insert(testImage("e1", 0))
        }
        bookId = createBook("图册", "e1")
        val root = File(context.cacheDir, "reader-test-${UUID.randomUUID()}").apply { mkdirs() }
        tempRoots += root
        launchUi(AssetStore(root, root))
        openBook("图册")

        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/2 页")
        tapRight()
        waitProgress("本篇第 2/2 页")
        ui.waitUntil(10000) {
            ui.onAllNodes(hasContentDescription("图片缺失", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun readerSlowDragBouncesBackUnderThresholdAndTurnsOnCommit() {
        val longBody = (1..200).joinToString("\n") { "第${it}行" }
        runBlocking {
            db.documentDao().insert(testEntry("e1", diaryDate = "2026-12-16", title = "长篇", body = longBody))
        }
        bookId = createBook("拖动书", "e1")
        launchUi()
        openBook("拖动书")
        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 0 && it.offset16 == 0 } == true
        }
        val before = progressAnchor()

        dragReader(-0.15f)
        waitProgress("第 1/1 篇 · 本篇第 1/")
        assertEquals(before, progressAnchor())

        dragReader(-0.5f)
        waitProgress("第 1/1 篇 · 本篇第 2/")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 0 && it.offset16 > 0 } == true
        }
    }

    @Test
    fun readerCancelledVerticalAndMultiTouchDragsDoNotTurnPages() {
        val longBody = (1..200).joinToString("\n") { "第${it}行" }
        runBlocking {
            db.documentDao().insert(testEntry("e1", diaryDate = "2026-12-16", title = "长篇", body = longBody))
        }
        bookId = createBook("取消书", "e1")
        launchUi()
        openBook("取消书")
        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 0 && it.offset16 == 0 } == true
        }
        val before = progressAnchor()

        // A cancel after the direction lock restores the confirmed page.
        ui.onNodeWithTag("reader").performTouchInput {
            val start = Offset(width / 2f, centerY)
            down(start)
            moveTo(start + Offset(-width * 0.3f, 0f), delayMillis = 150)
            moveTo(start + Offset(-width * 0.5f, 0f), delayMillis = 150)
            cancel()
        }
        ui.waitForIdle()
        waitProgress("第 1/1 篇 · 本篇第 1/")
        assertEquals(before, progressAnchor())

        // A vertical drag never locks a horizontal turn.
        ui.onNodeWithTag("reader").performTouchInput {
            val start = Offset(width / 2f, centerY)
            down(start)
            moveTo(start + Offset(0f, -width * 0.3f), delayMillis = 120)
            up()
        }
        ui.waitForIdle()
        waitProgress("第 1/1 篇 · 本篇第 1/")
        assertEquals(before, progressAnchor())

        // A second finger cancels the gesture instead of turning.
        ui.onNodeWithTag("reader").performTouchInput {
            val start = Offset(width / 2f, centerY)
            down(0, start)
            moveTo(0, start + Offset(-width * 0.3f, 0f), delayMillis = 120)
            down(1, start + Offset(width * 0.1f, 0f))
            up(0)
            up(1)
        }
        ui.waitForIdle()
        waitProgress("第 1/1 篇 · 本篇第 1/")
        assertEquals(before, progressAnchor())
    }

    @Test
    fun readerFirstPageRightDragReturnsToCoverWithoutWritingProgress() {
        runBlocking {
            db.documentDao().insert(testEntry("e1", diaryDate = "2026-12-16", title = "短篇", body = "短篇正文"))
        }
        bookId = createBook("封面书", "e1")
        launchUi()
        openBook("封面书")
        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/1 页")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 0 && it.offset16 == 0 } == true
        }
        val before = progressAnchor()
        assertNotNull(before)

        dragReader(0.5f)
        waitFor(hasTestTag("reader_start"))
        waitProgress("封面")
        assertEquals(before, progressAnchor())

        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/1 页")
        assertEquals(before, progressAnchor())
    }

    @Test
    fun readerDragsCrossChapterBoundariesAndRestoreLastPage() {
        runBlocking {
            db.documentDao().insert(testEntry("e1", diaryDate = "2026-12-16", title = "第一篇", body = "第一篇正文"))
            db.documentDao().insert(testEntry("e2", diaryDate = "2026-12-15", title = "第二篇", body = "第二篇正文"))
        }
        bookId = createBook("跨界书", "e1", "e2")
        launchUi()
        openBook("跨界书")
        ui.onNodeWithTag("book_read").performClick()
        waitFor(hasTestTag("reader_start"))
        ui.onNodeWithTag("reader_start").performClick()
        waitProgress("第 1/2 篇 · 本篇第 1/1 页")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 0 && it.offset16 == 0 } == true
        }

        dragReader(-0.5f)
        waitProgress("第 2/2 篇 · 本篇第 1/1 页")
        ui.waitUntil(10000) { progressAnchor()?.ordinal == 1 }
        val second = progressAnchor()!!
        assertEquals(0, second.block)
        assertEquals(0, second.offset16)

        dragReader(0.5f)
        waitProgress("第 1/2 篇 · 本篇第 1/1 页")
        ui.waitUntil(10000) { progressAnchor()?.ordinal == 0 }
        val back = progressAnchor()!!
        assertEquals(0, back.block)
        assertEquals(0, back.offset16)
    }
}
