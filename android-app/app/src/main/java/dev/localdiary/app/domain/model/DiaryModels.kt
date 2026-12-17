package dev.localdiary.app.domain.model

import java.time.LocalDate

/** Formal entry content. Active and trash reads are separate repository operations. */
data class Entry(
    val id: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val zoneId: String,
    val title: String,
    val body: String,
    val mood: String?,
    val place: String?,
    val favorite: Boolean,
    val createdMs: Long,
    val updatedMs: Long,
    val revision: Long,
    val images: List<String> = emptyList(),
    val placements: List<ImagePlacement> = emptyList(),
    val tags: List<String> = emptyList(),
)

data class EntryQuery(
    val text: String = "",
    val favorite: Boolean = false,
    val tag: String? = null,
    val mood: String? = null,
    val place: String? = null,
    val day: LocalDate? = null,
)

/** Lightweight projection for the timeline. */
data class EntrySummary(
    val id: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val title: String,
    val preview: String,
    val mood: String?,
    val favorite: Boolean,
    val thumb: String?,
)

/** Stable cursor for diaryDate/minute/id descending pagination. */
data class TimelineCursor(
    val diaryDate: LocalDate,
    val minute: Int,
    val id: String,
)

/** Validated, normalized input that can be inserted or used to update an entry. */
data class EntryDraftInput(
    val title: String,
    val body: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val zoneId: String,
)

enum class EntryField {
    TITLE,
    BODY,
    CONTENT,
}

sealed interface EntryValidationError {
    data class TooLong(val field: EntryField, val max: Int) : EntryValidationError
    data class InvalidCharacters(val field: EntryField) : EntryValidationError
    data object MissingImage : EntryValidationError
    data object Empty : EntryValidationError
}

sealed interface EntryValidationResult {
    data class Valid(val draft: EntryDraftInput) : EntryValidationResult
    data class Invalid(val error: EntryValidationError) : EntryValidationResult
}

sealed interface SaveEntryResult {
    data class Success(val entryId: String, val revision: Long) : SaveEntryResult
    data class Invalid(val error: EntryValidationError) : SaveEntryResult
    data object StaleRevision : SaveEntryResult
    data object NotFound : SaveEntryResult
    data class Failure(val cause: Throwable) : SaveEntryResult
}
