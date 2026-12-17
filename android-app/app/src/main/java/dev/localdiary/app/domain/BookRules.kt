package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookValidationError

/** Pure book input rules from docs/01-scope.md and docs/05-reader.md. */
object BookRules {
    const val MAX_TITLE_LENGTH = 40
    const val MIN_ENTRIES = 1
    const val MAX_ENTRIES = 365
    const val COVER_CLOTH = "CLOTH"
    const val COVER_CLOTH_GREEN = "CLOTH_GREEN"
    const val COVER_CLOTH_RED = "CLOTH_RED"
    const val DEFAULT_COVER = COVER_CLOTH

    val covers = listOf(COVER_CLOTH, COVER_CLOTH_GREEN, COVER_CLOTH_RED)

    fun normalizeTitle(raw: String): String = raw.trim()

    fun validTitle(raw: String): Boolean {
        val title = normalizeTitle(raw)
        return title.isNotEmpty() && MetadataRules.validLine(title, MAX_TITLE_LENGTH)
    }

    fun validCover(cover: String): Boolean = cover in covers

    fun validate(spec: BookSpec): BookValidationError? {
        if (spec.entries.isEmpty()) return BookValidationError.EmptySelection
        if (spec.entries.size > MAX_ENTRIES) return BookValidationError.TooManyEntries
        if (spec.entries.map { it.entryId }.distinct().size != spec.entries.size) {
            return BookValidationError.DuplicateEntry
        }
        if (!validTitle(spec.title)) return BookValidationError.InvalidTitle
        if (!validCover(spec.cover)) return BookValidationError.InvalidCover
        return null
    }
}
