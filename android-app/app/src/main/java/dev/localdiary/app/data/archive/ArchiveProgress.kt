package dev.localdiary.app.data.archive

internal enum class ArchiveWritePhase { RECORDS, ASSETS }

internal data class ArchiveWriteProgress(
    val phase: ArchiveWritePhase,
    val done: Long,
    val total: Long,
)

/** Estimates passed to the caller before the destination stream is opened. */
internal data class ArchiveExportBudget(
    val recordsBytes: Long,
    val assetBytes: Long,
    val totalBytes: Long,
)
