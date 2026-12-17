package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.ImagePlacement
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError

/** Draft persistence allows temporarily empty text but keeps every other input rule. */
object DraftRules {
    const val MAX_IMAGES = 9
    val digest = Regex("[0-9a-f]{64}")

    fun validImages(images: List<String>): Boolean =
        images.size <= MAX_IMAGES && images.distinct().size == images.size && images.all(digest::matches)

    fun normalize(snapshot: DraftSnapshot): DraftSnapshot =
        snapshot.copy(
            body = EntryRules.normalizeLineEndings(snapshot.body),
            place = MetadataRules.place(snapshot.place),
            tags = MetadataRules.sortedTags(snapshot.tags),
        )

    fun validationError(snapshot: DraftSnapshot): EntryValidationError? {
        val title = snapshot.title
        if (title.length > EntryRules.MAX_TITLE_LENGTH) {
            return EntryValidationError.TooLong(EntryField.TITLE, EntryRules.MAX_TITLE_LENGTH)
        }
        if (title.any { it == '\n' || it == '\r' || it == '\t' || it == '\u0000' } ||
            EntryRules.hasUnpairedSurrogate(title)
        ) {
            return EntryValidationError.InvalidCharacters(EntryField.TITLE)
        }

        val body = EntryRules.normalizeLineEndings(snapshot.body)
        if (body.length > EntryRules.MAX_BODY_LENGTH) {
            return EntryValidationError.TooLong(EntryField.BODY, EntryRules.MAX_BODY_LENGTH)
        }
        if (body.contains('\u0000') || EntryRules.hasUnpairedSurrogate(body)) {
            return EntryValidationError.InvalidCharacters(EntryField.BODY)
        }
        if (!MetadataRules.valid(snapshot.mood, snapshot.place, snapshot.tags) ||
            !ImagePlacement.validAll(body, snapshot.images.size, snapshot.placements) ||
            !validImages(snapshot.images) || snapshot.diaryDate !in DiaryDates.MIN_DATE..DiaryDates.MAX_DATE ||
            snapshot.minute !in 0..1439 ||
            snapshot.zoneId.isBlank()
        ) {
            return EntryValidationError.InvalidCharacters(EntryField.CONTENT)
        }
        return null
    }

    /** Code-point count used by the editor labels; storage limits still use UTF-16 units. */
    fun codePointCount(text: String): Int = text.codePointCount(0, text.length)
}
