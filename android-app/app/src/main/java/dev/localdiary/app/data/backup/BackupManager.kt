package dev.localdiary.app.data.backup

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.archive.ArchiveExportBudget
import dev.localdiary.app.data.archive.ArchiveIssue
import dev.localdiary.app.data.archive.ArchiveJobs
import dev.localdiary.app.data.archive.ArchiveLimits
import dev.localdiary.app.data.archive.ArchiveRejected
import dev.localdiary.app.data.archive.ArchiveSummary
import dev.localdiary.app.data.archive.ArchiveValidator
import dev.localdiary.app.data.archive.ArchiveWritePhase
import dev.localdiary.app.data.archive.ArchiveWriter
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.feature.editor.EditorSessions
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coordinates whole-database backup export/check. Export receives only a freshly created
 * SAF document (ActivityResultContracts.CreateDocument), so incompletely written targets
 * can be deleted without ever touching an existing user file.
 */
class BackupManager(
    private val context: Context,
    private val database: DiaryDb,
    private val clockProvider: ClockProvider,
    private val writeGate: WriteGate,
    private val images: AssetStore,
    private val sessions: EditorSessions,
    private val preferences: BackupPreferences,
    private val documents: DocumentAccess = ContentResolverDocuments(context.contentResolver),
    private val freeBytes: () -> Long? = {
        runCatching {
            context.getSystemService(StorageManager::class.java)
                .getAllocatableBytes(StorageManager.UUID_DEFAULT)
        }.getOrNull()
    },
) {
    private val writer = ArchiveWriter(context)
    private val validator = ArchiveValidator(context)

    val lastVerifiedMs = preferences.lastVerifiedMs

    suspend fun exportBackup(
        uri: Uri,
        onProgress: suspend (BackupProgress) -> Unit,
    ): BackupExportResult {
        if (!sessions.beginMaintenance()) {
            return BackupExportResult.Failed(
                reason = BackupFailure.EDITOR_BUSY,
                partialDeleteFailed = !deleteTarget(uri),
            )
        }
        var maintenanceHeld = true
        var exportedAt = 0L
        try {
            onProgress(BackupProgress(BackupProgressPhase.PREPARING))
            if (!sessions.flushAll()) {
                return BackupExportResult.Failed(
                    reason = BackupFailure.EDITOR_PENDING,
                    partialDeleteFailed = !deleteTarget(uri),
                )
            }
            exportedAt = clockProvider.now().toEpochMilli()
            try {
                writeGate.withLock {
                    images.reclaimLocked(database, database.assetDao().orphanAssets())
                    writer.writeLocked(
                        db = database,
                        exportedMs = exportedAt,
                        original = { hash -> images.original(hash) },
                        openNewOutput = { documents.openOutput(uri) },
                        onPreflight = { budget -> checkSpace(budget) },
                        onProgress = { progress ->
                            onProgress(
                                BackupProgress(
                                    phase = BackupProgressPhase.WRITING,
                                    done = progress.done,
                                    total = progress.total,
                                ),
                            )
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupSpaceException) {
                return BackupExportResult.Failed(BackupFailure.SPACE, !deleteTarget(uri))
            } catch (e: ArchiveRejected) {
                return BackupExportResult.Failed(mapIssue(e.issue), !deleteTarget(uri))
            } catch (e: IOException) {
                return BackupExportResult.Failed(BackupFailure.IO, !deleteTarget(uri))
            } catch (e: SecurityException) {
                return BackupExportResult.Failed(BackupFailure.IO, !deleteTarget(uri))
            } catch (e: Exception) {
                return BackupExportResult.Failed(BackupFailure.UNKNOWN, !deleteTarget(uri))
            }

            // The editor lock and maintenance pause end before the slower read-back verification.
            withContext(NonCancellable) { sessions.endMaintenance() }
            maintenanceHeld = false
            onProgress(BackupProgress(BackupProgressPhase.VERIFYING))
            val verification = try {
                verifyTarget(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TargetVerification.Unreadable
            }
            return when (verification) {
                is TargetVerification.Valid -> {
                    try {
                        preferences.markVerified(exportedAt)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The verified file is usable; the next successful export will retry the timestamp.
                    }
                    BackupExportResult.Success(verification.summary)
                }
                TargetVerification.Unreadable -> BackupExportResult.ExportedUnverified
                is TargetVerification.Invalid -> BackupExportResult.Failed(
                    BackupFailure.VERIFY_FAILED,
                    !deleteTarget(uri),
                )
            }
        } catch (e: CancellationException) {
            return BackupExportResult.Cancelled(!deleteTarget(uri))
        } catch (e: Exception) {
            return BackupExportResult.Failed(BackupFailure.UNKNOWN, !deleteTarget(uri))
        } finally {
            if (maintenanceHeld) {
                withContext(NonCancellable) { sessions.endMaintenance() }
            }
        }
    }

    suspend fun checkBackup(
        uri: Uri,
        onProgress: suspend (BackupProgress) -> Unit,
    ): BackupCheckResult {
        onProgress(BackupProgress(BackupProgressPhase.CHECKING))
        return try {
            when (val verification = verifyTarget(uri)) {
                is TargetVerification.Valid -> BackupCheckResult.Valid(verification.summary)
                is TargetVerification.Invalid -> BackupCheckResult.Invalid(verification.reason)
                TargetVerification.Unreadable -> BackupCheckResult.Failed(BackupFailure.IO)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArchiveRejected) {
            BackupCheckResult.Invalid(mapIssue(e.issue))
        } catch (e: IOException) {
            BackupCheckResult.Failed(BackupFailure.IO)
        } catch (e: Exception) {
            BackupCheckResult.Failed(BackupFailure.UNKNOWN)
        }
    }

    suspend fun usage(): BackupUsageInfo = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath(DiaryDb.NAME)
        val dbBytes = listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
        ).sumOf { file -> if (file.isFile) file.length() else 0L }
        val dao = database.archiveDao()
        val assetBytes = dao.assetBytes()
        val assetCount = dao.assetCount()
        val total = dbBytes + assetBytes
        val near = assetCount >= ArchiveLimits.ASSETS * 4 / 5 ||
            total >= ArchiveLimits.TOTAL * 4 / 5 ||
            total >= ArchiveLimits.ZIP * 4 / 5
        BackupUsageInfo(
            databaseBytes = dbBytes,
            assetBytes = assetBytes,
            assetCount = assetCount,
            nearLimit = near,
        )
    }

    private fun checkSpace(budget: ArchiveExportBudget) {
        val available = runCatching { freeBytes() }.getOrNull() ?: return
        val required = budget.recordsBytes + 64L * 1024 * 1024 + budget.totalBytes
        if (available < required) throw BackupSpaceException()
    }

    private suspend fun verifyTarget(uri: Uri): TargetVerification = ArchiveJobs.use(context) { dir ->
        val copy = File(dir, "target.zip")
        try {
            withContext(Dispatchers.IO) {
                documents.openInput(uri).use { input ->
                    copy.outputStream().buffered().use { output ->
                        copyLimited(input, output, ArchiveLimits.ZIP)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArchiveRejected) {
            return@use TargetVerification.Invalid(mapIssue(e.issue))
        } catch (e: IOException) {
            return@use TargetVerification.Unreadable
        } catch (e: SecurityException) {
            return@use TargetVerification.Unreadable
        } catch (e: Exception) {
            return@use TargetVerification.Unreadable
        }
        try {
            TargetVerification.Valid(validator.check(copy).toBackupSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArchiveRejected) {
            TargetVerification.Invalid(mapIssue(e.issue))
        } catch (e: IOException) {
            TargetVerification.Invalid(BackupFailure.IO)
        } catch (e: Exception) {
            TargetVerification.Invalid(BackupFailure.UNKNOWN)
        }
    }

    private suspend fun copyLimited(input: InputStream, output: OutputStream, limit: Long) {
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw ArchiveRejected(ArchiveIssue.LIMIT)
            output.write(buffer, 0, n)
        }
        output.flush()
    }

    private suspend fun deleteTarget(uri: Uri): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        try {
            documents.delete(uri)
        } catch (_: Exception) {
            false
        }
    }

    private fun ArchiveSummary.toBackupSummary(): BackupSummary = BackupSummary(
        active = active,
        trashed = trashed,
        drafts = drafts,
        images = manifest.counts.getValue("asset"),
        books = manifest.counts.getValue("book"),
        exportedAtMs = manifest.exportedMs,
    )

    private fun mapIssue(issue: ArchiveIssue): BackupFailure = when (issue) {
        ArchiveIssue.INVALID -> BackupFailure.INVALID
        ArchiveIssue.VERSION -> BackupFailure.VERSION
        ArchiveIssue.LIMIT -> BackupFailure.LIMIT
        ArchiveIssue.HASH -> BackupFailure.HASH
        ArchiveIssue.RELATION -> BackupFailure.RELATION
        ArchiveIssue.IMAGE -> BackupFailure.IMAGE
    }

    private sealed interface TargetVerification {
        data class Valid(val summary: BackupSummary) : TargetVerification
        data class Invalid(val reason: BackupFailure) : TargetVerification
        data object Unreadable : TargetVerification
    }

    private class BackupSpaceException : IOException("not enough free space")
}
