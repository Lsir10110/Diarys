package dev.localdiary.app.data.backup

import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.archive.ArchiveValidator
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.feature.editor.EditorSessions
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class T11BoundaryTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val root = File(ctx.cacheDir, "t11-${UUID.randomUUID()}").apply { mkdirs() }
    private val db = Room.inMemoryDatabaseBuilder(ctx, DiaryDb::class.java).build()
    private val sessions = EditorSessions()
    private val prefs = BackupPreferences(ctx)
    private val gate = WriteGate()
    private var time = 1800000000000L
    private val clock = object : ClockProvider {
        override fun now() = Instant.ofEpochMilli(time)
        override fun zone() = ZoneId.of("Asia/Shanghai")
    }
    private val repo = RoomDiaryRepository(db, clock, gate)
    private val uri = Uri.parse("content://test/synthetic")
    private var input: ByteArray? = null
    private var output = ByteArrayOutputStream()
    private var available = Long.MAX_VALUE
    private val docs = object : DocumentAccess {
        override fun openInput(uri: Uri) = (input ?: output.toByteArray()).inputStream()
        override fun openOutput(uri: Uri) = ByteArrayOutputStream().also { output = it }
        override fun delete(uri: Uri) = false
        override fun displayName(uri: Uri) = ".txt"
    }
    private val backup = BackupManager(ctx, db, clock, gate, AssetStore(root,root), sessions, prefs, docs) { available }
    private val txt = TxtManager(clock, repo, docs)
    private fun fixture() { input = inst.context.assets.open("valid-v1.zip").use { it.readBytes() } }
    @After fun close() { db.close(); root.deleteRecursively() }

    @Test fun rejectOldReadbackWithSameCounts() = runBlocking {
        val entry = testEntry(UUID.randomUUID().toString(), body = "old")
        db.documentDao().insert(entry)
        assertTrue(backup.exportBackup(uri, {}) is BackupExportResult.Success)
        val previous = output.toByteArray()
        val verified = prefs.lastVerifiedMs.first()
        assertEquals(time, verified)
        time += 60000
        assertTrue(repo.setFavorite(entry.id, entry.revision, true))
        input = previous
        val result = backup.exportBackup(uri, {})
        val after = prefs.lastVerifiedMs.first()
        assertFalse(output.toByteArray().contentEquals(previous))
        input = null
        assertTrue(backup.checkBackup(uri, {}) is BackupCheckResult.Valid)
        assertTrue("readback=$result, previousVerified=$verified, nowVerified=$after", result !is BackupExportResult.Success && verified == after)
    }

    @Test fun nonEmptyAfterPreview() = runBlocking {
        fixture()
        val row = testEntry(UUID.randomUUID().toString())
        val result = backup.restoreBackup(uri, {}) { db.documentDao().insert(row); true }
        assertEquals(BackupFailure.NOT_EMPTY, (result as RestoreBackupResult.Blocked).reason)
        assertEquals(row, db.documentDao().getById(row.id))
        assertEquals(0, db.archiveDao().assetCount())
        assertFalse(sessions.maintenance.value)
    }

    @Test fun spaceDropsAfterPreview() = runBlocking {
        fixture()
        val result = backup.restoreBackup(uri, {}) { available = 0L; true }
        assertEquals(BackupFailure.SPACE, (result as RestoreBackupResult.Blocked).reason)
        assertEquals(0, db.archiveDao().documentCount())
        assertFalse(sessions.maintenance.value)
    }

    @Test fun editorOpensAfterPreview() = runBlocking {
        fixture()
        val result = backup.restoreBackup(uri, {}) { sessions.acquire("second"); true }
        assertEquals(BackupFailure.EDITOR_BUSY, (result as RestoreBackupResult.Blocked).reason)
        assertEquals(0, db.archiveDao().documentCount())
        assertFalse(sessions.maintenance.value)
    }

    @Test fun previewUsesStagedCopy() = runBlocking {
        fixture()
        val result = backup.restoreBackup(uri, {}) { input = byteArrayOf(); true }
        assertEquals(2, (result as RestoreBackupResult.Success).summary.active)
        assertEquals(1, db.archiveDao().assetCount())
        assertFalse(sessions.maintenance.value)
    }

    @Test fun rejectDoubleBomOnly() = runBlocking {
        input = "\uFEFF\uFEFF".toByteArray()
        val result = txt.import(uri)
        assertEquals("$result", 0, db.archiveDao().draftCount())
    }

    @Test fun previewSkipsLeadingBlankLines() = runBlocking {
        input = ("\n".repeat(96) + "正文首行").toByteArray()
        val result = txt.import(uri) as TxtImportResult.Success
        assertTrue(db.documentDao().getById(result.draftId)!!.body.endsWith("正文首行"))
        assertEquals("正文首行", repo.drafts().single().preview)
    }

    @Test fun utf16LimitAndArchiveRoundTrip() = runBlocking {
        val text = "😀".repeat(25000)
        input = (text + "x").toByteArray()
        assertTrue(txt.import(uri) is TxtImportResult.Failed)
        input = text.toByteArray()
        val saved = txt.import(uri) as TxtImportResult.Success
        assertEquals(1, db.archiveDao().draftCount())
        input = null
        assertTrue(backup.exportBackup(uri, {}) is BackupExportResult.Success)
        assertEquals(1, db.documentDao().deleteDraft(saved.draftId, 1))
        assertTrue(backup.restoreBackup(uri, {}) { true } is RestoreBackupResult.Success)
        assertEquals(text, db.documentDao().getById(saved.draftId)!!.body)
    }

    @Test fun restoreReservesOnlyRemainingDiskGrowth() = runBlocking {
        fixture()
        val copy = File(root, "space-fixture.zip").also { it.writeBytes(input!!) }
        val recordsBytes = ArchiveValidator(ctx).check(copy).manifest.recordsBytes
        // Source, staged images/DB and staging files already occupy disk at this point.
        available = recordsBytes * 6 + 64L * 1024 * 1024
        val result = backup.restoreBackup(uri, {}) { true }
        assertTrue("expected success, got $result", result is RestoreBackupResult.Success)
    }
}
