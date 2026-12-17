package dev.localdiary.app.data.backup

enum class BackupFailure {
    EDITOR_BUSY,
    EDITOR_PENDING,
    NOT_EMPTY,
    SPACE,
    LIMIT,
    INVALID,
    VERSION,
    HASH,
    RELATION,
    IMAGE,
    IO,
    VERIFY_FAILED,
    UNKNOWN,
}

data class BackupSummary(
    val active: Int,
    val trashed: Int,
    val drafts: Int,
    val images: Int,
    val books: Int,
    val exportedAtMs: Long,
)

data class BackupUsageInfo(
    val databaseBytes: Long,
    val assetBytes: Long,
    val assetCount: Int,
    val nearLimit: Boolean,
) {
    val localBytes: Long get() = databaseBytes + assetBytes
}

enum class BackupProgressPhase { PREPARING, WRITING, VERIFYING, CHECKING, RESTORING }

data class BackupProgress(
    val phase: BackupProgressPhase,
    val done: Long = 0,
    val total: Long = 0,
)

sealed interface BackupExportResult {
    data class Success(val summary: BackupSummary) : BackupExportResult
    data object ExportedUnverified : BackupExportResult
    data class Failed(
        val reason: BackupFailure,
        val partialDeleteFailed: Boolean = false,
    ) : BackupExportResult
    data class Cancelled(val partialDeleteFailed: Boolean = false) : BackupExportResult
}

sealed interface BackupCheckResult {
    data class Valid(val summary: BackupSummary) : BackupCheckResult
    data class Invalid(val reason: BackupFailure) : BackupCheckResult
    data class Failed(val reason: BackupFailure) : BackupCheckResult
}

data class RestorePreview(
    val summary: BackupSummary,
    val archiveBytes: Long,
    val previewId: String,
)

sealed interface RestoreBackupResult {
    data class Success(val summary: BackupSummary) : RestoreBackupResult
    data class Blocked(
        val summary: BackupSummary,
        val archiveBytes: Long,
        val reason: BackupFailure,
    ) : RestoreBackupResult
    data class Failed(val reason: BackupFailure) : RestoreBackupResult
    data object Cancelled : RestoreBackupResult
}

enum class TxtFailure {
    TOO_LARGE,
    INVALID_ENCODING,
    EMPTY,
    TOO_LONG,
    INVALID_CHARACTERS,
    IO,
    STORAGE,
}

sealed interface TxtImportResult {
    data class Success(val draftId: String) : TxtImportResult
    data class Failed(val failure: TxtFailure) : TxtImportResult
}

sealed interface TxtExportResult {
    data object Success : TxtExportResult
    data object Empty : TxtExportResult
    data class Failed(val partialDeleteFailed: Boolean = false) : TxtExportResult
}
