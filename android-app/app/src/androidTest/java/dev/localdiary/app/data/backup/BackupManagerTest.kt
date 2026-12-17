package dev.localdiary.app.data.backup

import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.files.AssetStore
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "backup-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java)
        .allowMainThreadQueries()
        .build()
    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-17T01:30:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }
    private val images = AssetStore(root, root)
    private val sessions = EditorSessions()

    @After fun cleanup() {
        db.close()
        root.deleteRecursively()
    }

    private class FakeDocuments : DocumentAccess {
        val files = mutableMapOf<Uri, File>()
        val names = mutableMapOf<Uri, String>()
        val deleted = mutableSetOf<Uri>()
        var failDelete = false

        fun put(name: String, file: File, display: String? = null): Uri {
            val uri = Uri.parse("content://test/" + UUID.randomUUID())
            files[uri] = file
            if (display != null) names[uri] = display
            return uri
        }

        override fun openOutput(uri: Uri): OutputStream {
            val file = files[uri] ?: throw IOException("missing uri")
            return FileOutputStream(file)
        }

        override fun openInput(uri: Uri): InputStream {
            val file = files[uri] ?: throw IOException("missing uri")
            return FileInputStream(file)
        }

        override fun delete(uri: Uri): Boolean {
            if (failDelete) return false
            deleted += uri
            return files[uri]?.delete() ?: false
        }

        override fun displayName(uri: Uri): String? = names[uri] ?: files[uri]?.name
    }

    private fun manager(
        documents: DocumentAccess,
        freeBytes: () -> Long? = { Long.MAX_VALUE },
        editorSessions: EditorSessions = sessions,
    ): BackupManager = BackupManager(
        context = context,
        database = db,
        clockProvider = clock,
        writeGate = WriteGate(),
        images = images,
        sessions = editorSessions,
        preferences = BackupPreferences(context),
        documents = documents,
        freeBytes = freeBytes,
    )

    @Test fun exportWritesVerifiedArchiveReportsProgressAndRemembersSuccess() = runBlocking {
        val documents = FakeDocuments()
        val target = File(root, "target.zip")
        val uri = documents.put("target.zip", target, "Diary-backup.zip")
        val manager = manager(documents)
        val phases = mutableListOf<BackupProgressPhase>()

        val result = manager.exportBackup(uri) { progress -> phases += progress.phase }

        val success = result as? BackupExportResult.Success ?: error("expected success, got $result")
        assertEquals(0, success.summary.active)
        assertEquals(0, success.summary.trashed)
        assertEquals(0, success.summary.drafts)
        assertEquals(0, success.summary.images)
        assertEquals(clock.now().toEpochMilli(), success.summary.exportedAtMs)
        assertTrue(target.isFile && target.length() > 0)
        assertTrue(phases.contains(BackupProgressPhase.PREPARING))
        assertTrue(phases.contains(BackupProgressPhase.WRITING))
        assertTrue(phases.contains(BackupProgressPhase.VERIFYING))
        assertEquals(clock.now().toEpochMilli(), manager.lastVerifiedMs.first())
        assertFalse(uri in documents.deleted)
        assertFalse(sessions.maintenance.value)
        assertTrue(manager.checkBackup(uri) {} is BackupCheckResult.Valid)
    }

    @Test fun preflightFailureMapsToSpaceAndDeletesNewTarget() = runBlocking {
        val documents = FakeDocuments()
        val target = File(root, "space.zip").apply { writeBytes(byteArrayOf()) }
        val uri = documents.put("space.zip", target)
        val result = manager(documents, freeBytes = { 0L }).exportBackup(uri) {}

        assertTrue(result is BackupExportResult.Failed)
        result as BackupExportResult.Failed
        assertEquals(BackupFailure.SPACE, result.reason)
        assertFalse(result.partialDeleteFailed)
        assertFalse(target.exists())
        assertTrue(uri in documents.deleted)
    }

    @Test fun editorMaintenanceFlushesAndPausesBeforeExport() = runBlocking {
        val documents = FakeDocuments()
        val target = File(root, "pending.zip").apply { writeBytes(byteArrayOf()) }
        val uri = documents.put("pending.zip", target)
        val localSessions = EditorSessions()
        assertTrue(localSessions.acquire("editor-1"))
        var resumed = false
        localSessions.register(
            key = "editor-1",
            flush = { false },
            resume = { resumed = true },
        )
        val result = manager(documents, editorSessions = localSessions).exportBackup(uri) {}

        assertTrue(result is BackupExportResult.Failed)
        assertEquals(BackupFailure.EDITOR_PENDING, (result as BackupExportResult.Failed).reason)
        assertFalse(localSessions.maintenance.value)
        assertFalse(target.exists())
        assertTrue(resumed)
    }

    @Test fun sessionsBlockNewWritersDuringMaintenanceAndNotifyParticipantsToResume() = runBlocking {
        val localSessions = EditorSessions()
        assertTrue(localSessions.acquire("editor-1"))
        var resumed = false
        localSessions.register("editor-1", flush = { true }, resume = { resumed = true })

        assertTrue(localSessions.beginMaintenance())
        assertFalse(localSessions.acquire("editor-2"))
        assertTrue(localSessions.flushAll())
        assertFalse(localSessions.beginMaintenance())
        localSessions.endMaintenance()

        assertTrue(resumed)
        assertFalse(localSessions.maintenance.value)
        assertTrue(localSessions.acquire("editor-2"))
        localSessions.release("editor-2")
    }

    @Test fun checkRejectsGarbageAndMissingTargetWithoutDeletingTheChosenFile() = runBlocking {
        val documents = FakeDocuments()
        val garbage = File(root, "garbage.zip").apply { writeText("not an archive") }
        val uri = documents.put("garbage.zip", garbage)
        val missingUri = Uri.parse("content://test/missing")
        val manager = manager(documents)

        val invalid = manager.checkBackup(uri) {}
        assertTrue(invalid is BackupCheckResult.Invalid)
        assertEquals(BackupFailure.INVALID, (invalid as BackupCheckResult.Invalid).reason)
        assertTrue(garbage.exists())
        assertTrue(uri !in documents.deleted)

        val missing = manager.checkBackup(missingUri) {}
        assertTrue(missing is BackupCheckResult.Failed)
        assertEquals(BackupFailure.IO, (missing as BackupCheckResult.Failed).reason)
    }

    @Test fun cancellationDuringWriteDeletesTargetAndReportsPartialCleanup() = runBlocking {
        val documents = FakeDocuments()
        val target = File(root, "cancel.zip")
        val uri = documents.put("cancel.zip", target)
        val manager = manager(documents)
        var cancelled = false

        val result = manager.exportBackup(uri) { progress ->
            if (progress.phase == BackupProgressPhase.WRITING && !cancelled) {
                cancelled = true
                throw kotlinx.coroutines.CancellationException("test cancel")
            }
        }

        assertTrue(result is BackupExportResult.Cancelled)
        assertFalse((result as BackupExportResult.Cancelled).partialDeleteFailed)
        assertFalse(cancelled && target.exists())
        assertFalse(sessions.maintenance.value)
    }
}
