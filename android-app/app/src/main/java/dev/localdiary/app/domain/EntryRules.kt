package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.EntryValidationResult
import java.time.LocalDate

/** Pure input rules from docs/01-scope.md §6. */
object EntryRules {
    const val MAX_TITLE_LENGTH = 80
    const val MAX_BODY_LENGTH = 50_000
    const val PAGE_SIZE = 30
    const val FALLBACK_TITLE = "图片日记"

    fun validate(
        title: String,
        body: String,
        diaryDate: LocalDate,
        minute: Int,
        zoneId: String,
        hasImages: Boolean = false,
    ): EntryValidationResult {
        if (title.length > MAX_TITLE_LENGTH) {
            return EntryValidationResult.Invalid(
                EntryValidationError.TooLong(EntryField.TITLE, MAX_TITLE_LENGTH),
            )
        }
        if (hasSingleLineForbidden(title) || hasUnpairedSurrogate(title)) {
            return EntryValidationResult.Invalid(
                EntryValidationError.InvalidCharacters(EntryField.TITLE),
            )
        }

        val normalizedBody = normalizeLineEndings(body)
        if (normalizedBody.length > MAX_BODY_LENGTH) {
            return EntryValidationResult.Invalid(
                EntryValidationError.TooLong(EntryField.BODY, MAX_BODY_LENGTH),
            )
        }
        if (normalizedBody.contains('\u0000') || hasUnpairedSurrogate(normalizedBody)) {
            return EntryValidationResult.Invalid(
                EntryValidationError.InvalidCharacters(EntryField.BODY),
            )
        }
        if (diaryDate !in DiaryDates.MIN_DATE..DiaryDates.MAX_DATE || minute !in 0..1439) {
            return EntryValidationResult.Invalid(
                EntryValidationError.InvalidCharacters(EntryField.CONTENT),
            )
        }
        if (!hasImages && title.trim().isEmpty() && normalizedBody.trim().isEmpty()) {
            return EntryValidationResult.Invalid(EntryValidationError.Empty)
        }
        return EntryValidationResult.Valid(
            EntryDraftInput(
                title = title,
                body = normalizedBody,
                diaryDate = diaryDate,
                minute = minute,
                zoneId = zoneId,
            ),
        )
    }

    fun normalizeLineEndings(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    fun hasUnpairedSurrogate(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            when {
                ch.isHighSurrogate() -> {
                    if (index + 1 >= text.length || !text[index + 1].isLowSurrogate()) return true
                    index += 2
                }
                ch.isLowSurrogate() -> return true
                else -> index += 1
            }
        }
        return false
    }

    private fun hasSingleLineForbidden(text: String): Boolean =
        text.any { it == '\n' || it == '\r' || it == '\t' || it == '\u0000' }

    /** List title: non-blank title, else the first non-blank body line, else 图片日记. */
    fun displayTitle(title: String, body: String): String {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isNotEmpty()) return trimmedTitle
        val firstLine = body.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
        return firstLine ?: FALLBACK_TITLE
    }

    fun previewText(preview: String): String =
        preview.replace('\r', ' ').replace('\n', ' ').trim()

    fun moodLabel(mood: String?): String? = when (mood) {
        "CALM" -> "平静"
        "HAPPY" -> "开心"
        "EXCITED" -> "雀跃"
        "TIRED" -> "疲惫"
        "SAD" -> "难过"
        "OTHER" -> "其他"
        null -> null
        else -> mood.trim().takeIf { it.isNotEmpty() }
    }
}
