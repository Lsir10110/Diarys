package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.EntryValidationResult
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryRulesTest {
    private val date = LocalDate.of(2026, 12, 16)

    private fun validation(
        title: String = "标题",
        body: String = "正文",
        minute: Int = 600,
    ) = EntryRules.validate(title, body, date, minute, "Asia/Shanghai")

    @Test
    fun validatesAndNormalizesLineEndings() {
        val result = validation(title = "标题", body = "第一行\r\n第二行\r结尾")
        assertTrue(result is EntryValidationResult.Valid)
        val draft = (result as EntryValidationResult.Valid).draft
        assertEquals("第一行\n第二行\n结尾", draft.body)
        assertEquals(date, draft.diaryDate)
        assertEquals(600, draft.minute)
    }

    @Test
    fun enforcesTitleAndBodyLengthLimits() {
        assertTrue(validation(title = "a".repeat(80)) is EntryValidationResult.Valid)
        val longTitle = validation(title = "a".repeat(81))
        assertEquals(
            EntryValidationError.TooLong(dev.localdiary.app.domain.model.EntryField.TITLE, 80),
            (longTitle as EntryValidationResult.Invalid).error,
        )
        assertTrue(validation(body = "字".repeat(50_000)) is EntryValidationResult.Valid)
        val longBody = validation(body = "字".repeat(50_001))
        assertEquals(
            EntryValidationError.TooLong(dev.localdiary.app.domain.model.EntryField.BODY, 50_000),
            (longBody as EntryValidationResult.Invalid).error,
        )
    }

    @Test
    fun requiresAtLeastOneNonBlankTitleOrBody() {
        assertEquals(
            EntryValidationError.Empty,
            (validation(title = "", body = " \n\t") as EntryValidationResult.Invalid).error,
        )
        assertTrue(validation(title = "", body = "只有正文") is EntryValidationResult.Valid)
        assertTrue(validation(title = "只有标题", body = "") is EntryValidationResult.Valid)
    }

    @Test
    fun rejectsForbiddenCharactersAndUnpairedSurrogates() {
        assertTrue(validation(title = "a\tb") is EntryValidationResult.Invalid)
        assertTrue(validation(title = "a\nb") is EntryValidationResult.Invalid)
        assertTrue(validation(title = "a\u0000b") is EntryValidationResult.Invalid)
        assertTrue(validation(title = "\uD800") is EntryValidationResult.Invalid)
        assertTrue(validation(body = "a\u0000b") is EntryValidationResult.Invalid)
        assertTrue(validation(body = "\uDC00") is EntryValidationResult.Invalid)
        assertTrue(validation(body = "第一行\t第二行\n第三行") is EntryValidationResult.Valid)
        assertTrue(validation(body = "表情 😀 完整") is EntryValidationResult.Valid)
    }

    @Test
    fun derivesDisplayTitleAndPreview() {
        assertEquals("标题", EntryRules.displayTitle("  标题  ", "正文"))
        assertEquals("首个非空行", EntryRules.displayTitle("  ", "\n  \n首个非空行\n下一行"))
        assertEquals("图片日记", EntryRules.displayTitle("", " \n "))
        assertEquals("第一行 第二行", EntryRules.previewText("第一行\n第二行"))
        assertEquals("平静", EntryRules.moodLabel("CALM"))
        assertEquals(null, EntryRules.moodLabel(null))
        assertFalse(EntryRules.hasUnpairedSurrogate("😀"))
        assertTrue(EntryRules.hasUnpairedSurrogate("😀\uD83D"))
    }
}
