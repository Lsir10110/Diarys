package dev.localdiary.app.domain.model

import java.time.LocalDate

/** One CHAPTER snapshot loaded for reading. Never mutates the chapter. */
data class ReadingChapter(
    val id: String,
    val ordinal: Int,
    val title: String,
    val body: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val images: List<String>,
    val placements: List<ImagePlacement> = emptyList(),
)

sealed interface ProgressSaveResult {
    data object Success : ProgressSaveResult
    data object NotFound : ProgressSaveResult
    data object Invalid : ProgressSaveResult
    data class Failure(val cause: Throwable) : ProgressSaveResult
}
