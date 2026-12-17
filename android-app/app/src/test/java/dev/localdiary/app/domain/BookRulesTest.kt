package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookValidationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookRulesTest {
    private fun ref(id: String) = BookEntryRef(entryId = id, revision = 1)

    private fun spec(
        title: String = "山路",
        cover: String = BookRules.COVER_CLOTH,
        entries: List<BookEntryRef> = listOf(ref("e1")),
    ) = BookSpec(title = title, cover = cover, entries = entries)

    @Test
    fun validateAcceptsOneAndThreeHundredSixtyFiveEntries() {
        assertNull(BookRules.validate(spec()))
        assertNull(BookRules.validate(spec(entries = (0 until 365).map { ref("e-$it") })))
        assertEquals(BookValidationError.TooManyEntries,
            BookRules.validate(spec(entries = (0 until 366).map { ref("e-$it") })))
    }

    @Test
    fun validateRejectsEmptyDuplicateTitleAndCoverProblems() {
        assertEquals(BookValidationError.EmptySelection, BookRules.validate(spec(entries = emptyList())))
        assertEquals(
            BookValidationError.DuplicateEntry,
            BookRules.validate(spec(entries = listOf(ref("e1"), ref("e1")))),
        )
        assertEquals(BookValidationError.InvalidTitle, BookRules.validate(spec(title = "  ")))
        assertEquals(BookValidationError.InvalidTitle, BookRules.validate(spec(title = "第一行\n第二行")))
        assertEquals(BookValidationError.InvalidTitle, BookRules.validate(spec(title = "字".repeat(41))))
        assertEquals(BookValidationError.InvalidCover, BookRules.validate(spec(cover = "PAPER")))
        assertEquals(BookValidationError.InvalidCover, BookRules.validate(spec(cover = "")))
    }

    @Test
    fun normalizeAndCoverConstantsMatchSpec() {
        assertEquals("山路", BookRules.normalizeTitle("  山路 \t"))
        assertEquals(listOf("CLOTH", "CLOTH_GREEN", "CLOTH_RED"), BookRules.covers)
        assertEquals("CLOTH", BookRules.DEFAULT_COVER)
        assertNull(BookRules.validate(spec(title = "字".repeat(40), cover = BookRules.COVER_CLOTH_GREEN)))
        assertNull(BookRules.validate(spec(cover = BookRules.COVER_CLOTH_RED)))
    }
}
