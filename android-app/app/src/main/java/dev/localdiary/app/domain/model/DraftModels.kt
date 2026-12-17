package dev.localdiary.app.domain.model

import java.time.LocalDate

/** A persisted or not-yet-persisted editor draft. revision == 0 means unsaved. */
data class Draft(
    val id: String,
    val draftOf: String?,
    val baseRevision: Long?,
    val diaryDate: LocalDate,
    val minute: Int,
    val zoneId: String,
    val title: String,
    val body: String,
    val mood: String?,
    val place: String?,
    val createdMs: Long,
    val updatedMs: Long,
    val revision: Long,
    val tags: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val placements: List<ImagePlacement> = emptyList(),
)

/** Lightweight row used by the draft box. */
data class DraftSummary(
    val id: String,
    val draftOf: String?,
    val diaryDate: LocalDate,
    val minute: Int,
    val title: String,
    val preview: String,
    val updatedMs: Long,
    val revision: Long,
    val thumb: String? = null,
)

/** Immutable snapshot copied on the main thread before entering the write queue. */
data class DraftSnapshot(
    val title: String,
    val body: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val zoneId: String,
    val draftOf: String? = null,
    val baseRevision: Long? = null,
    val mood: String? = null,
    val place: String? = null,
    val tags: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val placements: List<ImagePlacement> = emptyList(),
)

sealed interface OpenDraftResult {
    data class Ready(
        val draft: Draft,
        val restored: Boolean = false,
        val staleBase: Boolean = false,
        val currentUpdatedMs: Long? = null,
    ) : OpenDraftResult

    data object NotFound : OpenDraftResult

    data class Failure(val cause: Throwable) : OpenDraftResult
}

sealed interface DraftSaveResult {
    data class Success(
        val revision: Long,
        val updatedMs: Long,
        val staleBase: Boolean = false,
        val currentUpdatedMs: Long? = null,
    ) : DraftSaveResult

    data class Invalid(val error: EntryValidationError) : DraftSaveResult

    data object NotFound : DraftSaveResult

    data object StaleRevision : DraftSaveResult

    data class Failure(val cause: Throwable) : DraftSaveResult
}

sealed interface DraftCommitResult {
    data class Success(val entryId: String, val revision: Long) : DraftCommitResult

    data class Conflict(
        val savedAtMs: Long,
        val currentUpdatedMs: Long?,
    ) : DraftCommitResult

    data object StaleRevision : DraftCommitResult

    data class Invalid(val error: EntryValidationError) : DraftCommitResult

    data object NotFound : DraftCommitResult

    data class Failure(val cause: Throwable) : DraftCommitResult
}

sealed interface DraftDiscardResult {
    data object Success : DraftDiscardResult

    data object StaleRevision : DraftDiscardResult

    data class Failure(val cause: Throwable) : DraftDiscardResult
}
