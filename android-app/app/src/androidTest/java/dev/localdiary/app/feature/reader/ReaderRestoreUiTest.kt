package dev.localdiary.app.feature.reader

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.BackupPreferences
import dev.localdiary.app.data.backup.DocumentAccess
import dev.localdiary.app.data.backup.RestoreBackupResult
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.MemoryReaderPreferences
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.feature.testTxtManager
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.components.LocalAssetStore
import dev.localdiary.app.ui.theme.DiaryTheme
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ReaderRestoreUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private lateinit var clock: ClockProvider
    private lateinit var sessions: EditorSessions
    private lateinit var images: AssetStore
    private var root = File("")
    private var nextId = 0

    private class FakeDocuments : DocumentAccess {
        val files = mutableMapOf<Uri, File>()

        fun put(file: File): Uri {
            val uri = Uri.parse("content://test/" + UUID.randomUUID())
            files[uri] = file
            return uri
        }

        override fun openOutput(uri: Uri): OutputStream =
            FileOutputStream(files[uri] ?: throw IOException("missing uri"))

        override fun openInput(uri: Uri): InputStream =
            FileInputStream(files[uri] ?: throw IOException("missing uri"))

        override fun delete(uri: Uri): Boolean = files[uri]?.delete() ?: false

        override fun displayName(uri: Uri): String? = files[uri]?.name
    }

    @Before
    fun start() {
        clock = object : ClockProvider {
            override fun now() = Instant.parse("2026-12-17T02:00:00Z")
            override fun zone() = ZoneId.of("Asia/Shanghai")
        }
        root = File(context.cacheDir, "reader-restore-test-${UUID.randomUUID()}").apply { mkdirs() }
        val files = File(root, "files").apply { mkdirs() }
        val cache = File(root, "cache").apply { mkdirs() }
        images = AssetStore(files, cache)
        sessions = EditorSessions()
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomDiaryRepository(db, clock, idGenerator = { "restored-${nextId++}" })
    }

    @After
    fun finish() {
        db.close()
        root.deleteRecursively()
    }

    private fun waitAny(matcher: SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private fun waitProgress(prefix: String) {
        ui.waitUntil(10000) {
            ui.onAllNodes(hasTestTag("reader_progress_line") and hasText(prefix, substring = true))
                .fetchSemanticsNodes().size == 1
        }
    }

    private fun progressAnchor(): BookProgress? = runBlocking {
        db.anchorDao().get(FIXTURE_BOOK_ID, "PROGRESS")?.let { BookProgress(it.ordinal, it.block, it.offset16) }
    }

    private fun bookmarkAnchor(): BookProgress? = runBlocking {
        db.anchorDao().get(FIXTURE_BOOK_ID, "BOOKMARK")?.let { BookProgress(it.ordinal, it.block, it.offset16) }
    }

    @Test
    fun restoredBookOpensInShelfWithItsChapterSnapshotAndAnchors() {
        val documents = FakeDocuments()
        val copy = File(root, "fixtures/valid-v1.zip")
        copy.parentFile?.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open("valid-v1.zip").use { input ->
            copy.outputStream().use { output -> input.copyTo(output) }
        }
        val uri = documents.put(copy)
        val manager = BackupManager(
            context = context,
            database = db,
            clockProvider = clock,
            writeGate = WriteGate(),
            images = images,
            sessions = sessions,
            preferences = BackupPreferences(context),
            documents = documents,
            freeBytes = { Long.MAX_VALUE },
        )
        val result = runBlocking { manager.restoreBackup(uri, {}) { true } }
        assertTrue("expected success, got $result", result is RestoreBackupResult.Success)
        val second = runBlocking { manager.restoreBackup(uri, {}) { true } }
        assertTrue("expected blocked, got $second", second is RestoreBackupResult.Blocked)

        val progress = runBlocking { db.anchorDao().get(FIXTURE_BOOK_ID, "PROGRESS") }
        val bookmark = runBlocking { db.anchorDao().get(FIXTURE_BOOK_ID, "BOOKMARK") }
        assertEquals(BookProgress(0, 0, 5), progress?.let { BookProgress(it.ordinal, it.block, it.offset16) })
        assertEquals(BookProgress(0, 1, 0), bookmark?.let { BookProgress(it.ordinal, it.block, it.offset16) })

        val prefs = MemoryReaderPreferences()
        ui.setContent {
            CompositionLocalProvider(LocalAssetStore provides images) {
                DiaryTheme {
                    DiaryNavHost(
                        repository = repository,
                        clockProvider = clock,
                        sessions = sessions,
                        backupManager = manager,
                        txtManager = testTxtManager(context, clock, repository),
                        readerPreferences = prefs,
                        assetStore = images,
                    )
                }
            }
        }

        waitAny(hasText("书架"))
        ui.onNodeWithText("书架").performClick()
        waitFor(hasText("十二月"))
        ui.onNodeWithText("十二月").performClick()
        waitFor(hasTestTag("book_detail"))
        waitAny(hasText("江边散步"))
        waitFor(hasText("上次读到第 1 章"))
        waitFor(hasText("继续阅读"))

        ui.onNodeWithTag("book_read").performClick()
        waitProgress("第 1/1 篇 · 本篇第 1/2 页")
        ui.waitForIdle()
        assertEquals(BookProgress(0, 0, 5), progressAnchor())
        assertEquals(BookProgress(0, 1, 0), bookmarkAnchor())
        waitFor(hasTestTag("reader_bookmark") and hasText("替换书签"))

        ui.onNodeWithTag("reader_toc").performClick()
        waitFor(hasTestTag("reader_toc_item_0"))
        waitAny(hasText("江边散步"))
        ui.onNodeWithTag("reader_toc_close").performClick()
        waitFor(hasTestTag("reader_bookmark"))

        ui.onNodeWithTag("reader").performTouchInput { click(Offset(width * 0.9f, centerY)) }
        waitProgress("第 1/1 篇 · 本篇第 2/2 页")
        ui.waitUntil(10000) {
            progressAnchor()?.let { it.ordinal == 0 && it.block == 1 && it.offset16 == 0 } == true
        }
        waitFor(hasTestTag("reader_bookmark") and hasText("取消书签"))
        waitAny(hasContentDescription("第 1 张图片"))

        ui.onNodeWithTag("reader_bookmark").performClick()
        ui.waitUntil(10000) { bookmarkAnchor() == null }
        waitFor(hasTestTag("reader_bookmark") and hasText("书签"))
        assertEquals(BookProgress(0, 1, 0), progressAnchor())

        ui.onNodeWithTag("reader_bookmark").performClick()
        ui.waitUntil(10000) { bookmarkAnchor() == BookProgress(0, 1, 0) }
        waitFor(hasTestTag("reader_bookmark") and hasText("取消书签"))
        assertEquals(BookProgress(0, 1, 0), progressAnchor())
    }

    private companion object {
        const val FIXTURE_BOOK_ID = "00000000-0000-4000-8000-000000000010"
    }
}
