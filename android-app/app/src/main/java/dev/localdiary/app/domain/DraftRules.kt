package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError

/** Draft persistence allows temporarily empty text but keeps every other input rule. */
object DraftRules {
    fun normalize(snapshot: DraftSnapshot): DraftSnapshot =
        snapshot.copy(body = EntryRules.normalizeLineEndings(snapshot.body))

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
        if (snapshot.diaryDate !in DiaryDates.MIN_DATE..DiaryDates.MAX_DATE ||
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
