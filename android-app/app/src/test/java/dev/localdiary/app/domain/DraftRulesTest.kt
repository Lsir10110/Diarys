package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DraftRulesTest {
    private fun snapshot(
        title: String = "标题",
        body: String = "正文",
        date: LocalDate = LocalDate.of(2026, 12, 16),
        minute: Int = 600,
        zone: String = "Asia/Shanghai",
    ) = DraftSnapshot(
        title = title,
        body = body,
        diaryDate = date,
        minute = minute,
        zoneId = zone,
    )

    @Test
    fun draftAllowsEmptyTextButNormalizesLineEndings() {
        val normalized = DraftRules.normalize(snapshot(title = "", body = "a\r\nb\rc"))
        assertEquals("a\nb\nc", normalized.body)
        assertNull(DraftRules.validationError(normalized))
    }

    @Test
    fun draftRejectsLengthCharactersAndMetadataOutsideRules() {
        assertEquals(
            EntryValidationError.TooLong(EntryField.TITLE, 80),
            DraftRules.validationError(snapshot(title = "a".repeat(81))),
        )
        assertEquals(
            EntryValidationError.InvalidCharacters(EntryField.TITLE),
            DraftRules.validationError(snapshot(title = "标题\n")),
        )
        assertEquals(
            EntryValidationError.TooLong(EntryField.BODY, 50_000),
            DraftRules.validationError(snapshot(body = "字".repeat(50_001))),
        )
        assertEquals(
            EntryValidationError.InvalidCharacters(EntryField.BODY),
            DraftRules.validationError(snapshot(body = "x\u0000y")),
        )
        assertEquals(
            EntryValidationError.InvalidCharacters(EntryField.BODY),
            DraftRules.validationError(snapshot(body = "x\uD800y")),
        )
        assertEquals(
            EntryValidationError.InvalidCharacters(EntryField.CONTENT),
            DraftRules.validationError(snapshot(minute = 1440)),
        )
        assertEquals(
            EntryValidationError.InvalidCharacters(EntryField.CONTENT),
            DraftRules.validationError(snapshot(zone = " ")),
        )
    }

    @Test
    fun displayCountUsesUnicodeCodePoints() {
        assertEquals(2, DraftRules.codePointCount("😀😀"))
        assertEquals(2, DraftRules.codePointCount("😀a"))
        assertEquals(3, DraftRules.codePointCount("😀a😀"))
    }
}
