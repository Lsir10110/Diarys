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
import dev.localdiary.app.data.archive.ArchiveRecords
import dev.localdiary.app.data.archive.ArchiveSummary
import dev.localdiary.app.data.archive.ArchiveValidator
import dev.localdiary.app.data.archive.ArchiveWritePhase
import dev.localdiary.app.data.archive.ArchiveWriter
import dev.localdiary.app.data.archive.ManifestV1
import dev.localdiary.app.data.archive.eachAsset
import dev.localdiary.app.data.archive.Table
import dev.localdiary.app.data.archive.TargetNotEmptyException
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.files.ImageRejected
import dev.localdiary.app.feature.editor.EditorSessions
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class RestoreHooks {
    var afterImagesMoved: Int? = null
    var afterTableCopied: (suspend (Table) -> Unit)? = null
}

internal fun isBackupNearLimit(
    assetCount: Int,
    totalBytes: Long,
    recordsBytes: Long?,
    recordsTooLarge: Boolean,
): Boolean = assetCount >= ArchiveLimits.ASSETS * 4 / 5 ||
    totalBytes >= ArchiveLimits.TOTAL * 4 / 5 ||
    totalBytes >= ArchiveLimits.ZIP * 4 / 5 ||
    recordsTooLarge ||
    (recordsBytes != null && recordsBytes >= ArchiveLimits.RECORDS * 4 / 5)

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
    internal val restoreHooks = RestoreHooks()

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
        lateinit var expectedManifest: ManifestV1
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
                expectedManifest = writeGate.withLock {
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
                verifyTarget(uri, expectedManifest)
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

    suspend fun restoreBackup(
        uri: Uri,
        onProgress: suspend (BackupProgress) -> Unit,
        onPreview: suspend (RestorePreview) -> Boolean,
    ): RestoreBackupResult {
        var previewSummary: BackupSummary? = null
        var archiveBytes = 0L
        onProgress(BackupProgress(BackupProgressPhase.CHECKING))
        return try {
            ArchiveJobs.use(context) { dir ->
                val copy = File(dir, "restore.zip")
                withContext(Dispatchers.IO) {
                    documents.openInput(uri).use { input ->
                        copy.outputStream().buffered().use { output ->
                            copyLimited(input, output, ArchiveLimits.ZIP)
                        }
                    }
                }
                archiveBytes = copy.length()
                validator.withStaged(copy) { summary, staged, root ->
                    val backupSummary = summary.toBackupSummary()
                    previewSummary = backupSummary
                    // The source copy, staged images, and staging DB already occupy space here.
                    // Reserve only the remaining database/journal growth; restore moves images.
                    val required = summary.manifest.recordsBytes * 6 + 64L * 1024 * 1024
                    if (!hasSpace(required)) {
                        return@withStaged RestoreBackupResult.Blocked(
                            backupSummary,
                            archiveBytes,
                            BackupFailure.SPACE,
                        )
                    }
                    if (sessions.maintenance.value || sessions.hasActive()) {
                        return@withStaged RestoreBackupResult.Blocked(
                            backupSummary,
                            archiveBytes,
                            BackupFailure.EDITOR_BUSY,
                        )
                    }
                    if (!ArchiveRecords.isEmpty(database)) {
                        return@withStaged RestoreBackupResult.Blocked(
                            backupSummary,
                            archiveBytes,
                            BackupFailure.NOT_EMPTY,
                        )
                    }
                    currentCoroutineContext().ensureActive()
                    val preview = RestorePreview(
                        summary = backupSummary,
                        archiveBytes = archiveBytes,
                        previewId = UUID.randomUUID().toString(),
                    )
                    if (!onPreview(preview)) return@withStaged RestoreBackupResult.Cancelled
                    commitRestore(summary, staged, root, preview, onProgress)
                }
            }
        } catch (e: CancellationException) {
            RestoreBackupResult.Cancelled
        } catch (e: ArchiveRejected) {
            RestoreBackupResult.Failed(mapIssue(e.issue))
        } catch (e: ImageRejected) {
            RestoreBackupResult.Failed(BackupFailure.IMAGE)
        } catch (e: TargetNotEmptyException) {
            val summary = previewSummary
            if (summary == null) {
                RestoreBackupResult.Failed(BackupFailure.RELATION)
            } else {
                RestoreBackupResult.Blocked(summary, archiveBytes, BackupFailure.NOT_EMPTY)
            }
        } catch (e: IOException) {
            RestoreBackupResult.Failed(BackupFailure.IO)
        } catch (e: SecurityException) {
            RestoreBackupResult.Failed(BackupFailure.IO)
        } catch (e: Exception) {
            RestoreBackupResult.Failed(BackupFailure.UNKNOWN)
        }
    }

    private suspend fun commitRestore(
        summary: ArchiveSummary,
        staged: DiaryDb,
        root: File,
        preview: RestorePreview,
        onProgress: suspend (BackupProgress) -> Unit,
    ): RestoreBackupResult {
        if (!sessions.beginMaintenance()) {
            return RestoreBackupResult.Blocked(preview.summary, preview.archiveBytes, BackupFailure.EDITOR_BUSY)
        }
        var maintenanceHeld = true
        var committed = false
        val createdFiles = mutableListOf<File>()
        try {
            if (sessions.hasActive()) {
                return RestoreBackupResult.Blocked(preview.summary, preview.archiveBytes, BackupFailure.EDITOR_BUSY)
            }
            onProgress(BackupProgress(BackupProgressPhase.RESTORING))
            // Source, staged images, and temporary DB are already on disk; no duplicate media copy.
            val required = summary.manifest.recordsBytes * 6 + 64L * 1024 * 1024
            if (!hasSpace(required)) {
                return RestoreBackupResult.Blocked(preview.summary, preview.archiveBytes, BackupFailure.SPACE)
            }
            withContext(NonCancellable) {
                writeGate.withLock {
                    if (!ArchiveRecords.isEmpty(database)) {
                        throw TargetNotEmptyException()
                    }
                    var moved = 0
                    staged.eachAsset { asset ->
                        val created = images.promoteRestore(File(root, asset.sha256), asset)
                        if (created != null) {
                            createdFiles.add(created)
                            moved += 1
                            restoreHooks.afterImagesMoved?.let { limit ->
                                if (moved >= limit) throw IOException("injected image failure")
                            }
                        }
                    }
                    ArchiveRecords.copyToEmptyLocked(staged, database, summary.manifest) { table ->
                        restoreHooks.afterTableCopied?.invoke(table)
                    }
                }
            }
            committed = true
            withContext(NonCancellable) { sessions.endMaintenance() }
            maintenanceHeld = false
            return RestoreBackupResult.Success(preview.summary)
        } finally {
            if (maintenanceHeld) {
                withContext(NonCancellable) {
                    if (!committed) {
                        createdFiles.forEach { it.delete() }
                    }
                    sessions.endMaintenance()
                }
            }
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
        var recordsBytes: Long? = null
        var recordsTooLarge = false
        try {
            val counter = CountingOutputStream()
            writeGate.withLock {
                ArchiveRecords.writeLocked(database, counter, clockProvider.now().toEpochMilli())
            }
            recordsBytes = counter.count
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArchiveRejected) {
            if (e.issue == ArchiveIssue.LIMIT) recordsTooLarge = true
        } catch (_: Exception) {
            // Keep asset/count warnings even if the exact record scan cannot complete.
        }
        val near = isBackupNearLimit(assetCount, total, recordsBytes, recordsTooLarge)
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

    private fun hasSpace(required: Long): Boolean {
        val available = runCatching { freeBytes() }.getOrNull() ?: return true
        return available >= required
    }

    private suspend fun verifyTarget(
        uri: Uri,
        expectedManifest: ManifestV1? = null,
    ): TargetVerification = ArchiveJobs.use(context) { dir ->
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
            val summary = validator.check(copy)
            if (expectedManifest != null && summary.manifest != expectedManifest) {
                TargetVerification.Invalid(BackupFailure.VERIFY_FAILED)
            } else {
                TargetVerification.Valid(summary.toBackupSummary())
            }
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

    private class CountingOutputStream : OutputStream() {
        var count: Long = 0
            private set

        override fun write(b: Int) {
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            count += len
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
