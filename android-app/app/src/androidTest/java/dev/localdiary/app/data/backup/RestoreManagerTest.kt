package dev.localdiary.app.data.backup

import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.archive.ArchiveRecords
import dev.localdiary.app.data.archive.ArchiveValidator
import dev.localdiary.app.data.archive.Table
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.files.digest
import dev.localdiary.app.feature.editor.EditorSessions
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "restore-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java)
        .allowMainThreadQueries()
        .build()
    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-17T01:30:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }
    private val images = AssetStore(root, root)
    private val sessions = EditorSessions()

    @After
    fun cleanup() {
        db.close()
        root.deleteRecursively()
    }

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

    private data class ArchiveFacts(
        val summary: BackupSummary,
        val assetHash: String,
        val counts: Map<String, Int>,
    )

    private fun manager(
        documents: DocumentAccess,
        freeBytes: () -> Long? = { Long.MAX_VALUE },
        localSessions: EditorSessions = sessions,
    ): BackupManager = BackupManager(
        context = context,
        database = db,
        clockProvider = clock,
        writeGate = WriteGate(),
        images = images,
        sessions = localSessions,
        preferences = BackupPreferences(context),
        documents = documents,
        freeBytes = freeBytes,
    )

    private fun copyFixture(name: String, target: File): File {
        target.parentFile?.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target
    }

    private suspend fun facts(copy: File): ArchiveFacts =
        ArchiveValidator(context).withStaged(copy) { summary, staged, _ ->
            ArchiveFacts(
                summary = BackupSummary(
                    active = summary.active,
                    trashed = summary.trashed,
                    drafts = summary.drafts,
                    images = summary.manifest.counts.getValue("asset"),
                    books = summary.manifest.counts.getValue("book"),
                    exportedAtMs = summary.manifest.exportedMs,
                ),
                assetHash = staged.archiveDao().assets("").single().sha256,
                counts = summary.manifest.counts,
            )
        }

    private fun stagingSnapshot(): Set<String> =
        File(context.noBackupFilesDir, "staging").listFiles().orEmpty()
            .filter { it.name.startsWith("archive-") }
            .map { it.name }
            .toSet()

    @Test
    fun restoreIntoEmptyDatabaseWritesRowsMediaAndBlocksSecondRestore() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val expected = facts(copy)
        val manager = manager(documents)
        val phases = mutableListOf<BackupProgressPhase>()
        var preview: RestorePreview? = null
        val beforeStaging = stagingSnapshot()

        val result = manager.restoreBackup(
            uri = uri,
            onProgress = { phases += it.phase },
            onPreview = { value ->
                preview = value
                true
            },
        )

        val success = result as? RestoreBackupResult.Success ?: error("expected success, got $result")
        assertEquals(expected.summary, success.summary)
        val shown = preview ?: error("preview not requested")
        assertEquals(expected.summary, shown.summary)
        assertEquals(copy.length(), shown.archiveBytes)
        assertTrue(shown.previewId.isNotBlank())
        assertEquals(expected.counts, ArchiveRecords.counts(db))
        assertEquals(2, db.archiveDao().activeCount())
        assertEquals(1, db.archiveDao().trashCount())
        assertEquals(2, db.archiveDao().draftCount())
        assertEquals(1, db.archiveDao().assetCount())
        assertEquals(1, db.archiveDao().bookCount())
        val asset = db.archiveDao().assets("").single()
        val file = images.original(asset.sha256)
        assertTrue(file.isFile)
        assertEquals(asset.bytes, file.length())
        assertEquals(asset.sha256, file.digest())
        assertTrue(phases.contains(BackupProgressPhase.CHECKING))
        assertTrue(phases.contains(BackupProgressPhase.RESTORING))
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())

        val beforeCounts = ArchiveRecords.counts(db)
        var secondPreview = false
        val second = manager.restoreBackup(uri, {}) {
            secondPreview = true
            true
        }
        val blocked = second as? RestoreBackupResult.Blocked ?: error("expected blocked, got $second")
        assertEquals(BackupFailure.NOT_EMPTY, blocked.reason)
        assertEquals(expected.summary, blocked.summary)
        assertFalse(secondPreview)
        assertEquals(beforeCounts, ArchiveRecords.counts(db))
        assertTrue(file.isFile)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun nonEmptyTargetIsBlockedWithoutPreviewOrChanges() = runBlocking {
        db.documentDao().insert(testEntry("existing"))
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val expected = facts(copy)
        val beforeStaging = stagingSnapshot()
        var previewed = false

        val result = manager(documents).restoreBackup(uri, {}) {
            previewed = true
            true
        }

        val blocked = result as? RestoreBackupResult.Blocked ?: error("expected blocked, got $result")
        assertEquals(BackupFailure.NOT_EMPTY, blocked.reason)
        assertEquals(expected.summary, blocked.summary)
        assertFalse(previewed)
        assertEquals("existing", db.documentDao().getById("existing")?.id)
        assertEquals(1, db.archiveDao().documentCount())
        assertEquals(0, db.archiveDao().assetCount())
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun activeEditorSessionBlocksRestore() = runBlocking {
        val localSessions = EditorSessions()
        assertTrue(localSessions.acquire("editor-1"))
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        var previewed = false

        val result = manager(documents, localSessions = localSessions).restoreBackup(uri, {}) {
            previewed = true
            true
        }

        val blocked = result as? RestoreBackupResult.Blocked ?: error("expected blocked, got $result")
        assertEquals(BackupFailure.EDITOR_BUSY, blocked.reason)
        assertFalse(previewed)
        assertTrue(ArchiveRecords.isEmpty(db))
        localSessions.release("editor-1")
        assertTrue(localSessions.acquire("editor-2"))
        localSessions.release("editor-2")
        assertFalse(localSessions.hasActive())
    }

    @Test
    fun insufficientSpaceBlocksBeforePreviewAndLeavesNoFiles() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        var previewed = false
        val beforeStaging = stagingSnapshot()

        val result = manager(documents, freeBytes = { 0L }).restoreBackup(uri, {}) {
            previewed = true
            true
        }

        val blocked = result as? RestoreBackupResult.Blocked ?: error("expected blocked, got $result")
        assertEquals(BackupFailure.SPACE, blocked.reason)
        assertFalse(previewed)
        assertTrue(ArchiveRecords.isEmpty(db))
        assertTrue(images.original("00".repeat(32)).parentFile!!.parentFile!!.walkTopDown().none { it.isFile })
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun invalidArchiveFailsWithoutWritingRows() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("future-v1.zip", File(root, "fixtures/future.zip"))
        val uri = documents.put(copy)
        val beforeStaging = stagingSnapshot()
        var previewed = false

        val result = manager(documents).restoreBackup(uri, {}) {
            previewed = true
            true
        }

        val failed = result as? RestoreBackupResult.Failed ?: error("expected failed, got $result")
        assertEquals(BackupFailure.VERSION, failed.reason)
        assertFalse(previewed)
        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun previewDeclineCancelsCleanly() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val beforeStaging = stagingSnapshot()

        val result = manager(documents).restoreBackup(uri, {}) { false }

        assertTrue(result is RestoreBackupResult.Cancelled)
        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun cancellationDuringPreviewCleansStagingWithoutWriting() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val beforeStaging = stagingSnapshot()
        val previewed = CompletableDeferred<Unit>()
        val manager = manager(documents)
        val job = launch(Dispatchers.Default) {
            manager.restoreBackup(uri, {}) {
                previewed.complete(Unit)
                awaitCancellation()
            }
        }

        previewed.await()
        job.cancel()
        job.join()

        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun imageMoveFailureRollsBackRowsAndCreatedFiles() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val expected = facts(copy)
        val beforeStaging = stagingSnapshot()
        val manager = manager(documents).apply {
            restoreHooks.afterImagesMoved = 1
        }

        val result = manager.restoreBackup(uri, {}) { true }

        val failed = result as? RestoreBackupResult.Failed ?: error("expected failed, got $result")
        assertEquals(BackupFailure.IO, failed.reason)
        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(images.original(expected.assetHash).exists())
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun imageConflictAbortsWithoutOverwritingExistingFile() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val expected = facts(copy)
        val existing = images.original(expected.assetHash)
        existing.parentFile!!.mkdirs()
        existing.writeBytes(byteArrayOf(1, 2, 3))
        val beforeStaging = stagingSnapshot()

        val result = manager(documents).restoreBackup(uri, {}) { true }

        val failed = result as? RestoreBackupResult.Failed ?: error("expected failed, got $result")
        assertEquals(BackupFailure.IMAGE, failed.reason)
        assertEquals(listOf<Byte>(1, 2, 3), existing.readBytes().toList())
        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }

    @Test
    fun databaseCopyFailureRollsBackTransactionAndDeletesMovedMedia() = runBlocking {
        val documents = FakeDocuments()
        val copy = copyFixture("valid-v1.zip", File(root, "fixtures/valid.zip"))
        val uri = documents.put(copy)
        val expected = facts(copy)
        val beforeStaging = stagingSnapshot()
        val manager = manager(documents).apply {
            restoreHooks.afterTableCopied = { table ->
                if (table == Table.DOCUMENT) throw IOException("injected database failure")
            }
        }

        val result = manager.restoreBackup(uri, {}) { true }

        val failed = result as? RestoreBackupResult.Failed ?: error("expected failed, got $result")
        assertEquals(BackupFailure.IO, failed.reason)
        assertTrue(ArchiveRecords.isEmpty(db))
        assertFalse(images.original(expected.assetHash).exists())
        assertFalse(sessions.maintenance.value)
        assertEquals(beforeStaging, stagingSnapshot())
    }
}
