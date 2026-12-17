package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.BookProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingProgressRulesTest {
    @Test
    fun normalizeRejectsNegativeOrdinalAndOutOfRangeBlocks() {
        assertNull(ReadingProgressRules.normalize(BookProgress(-1, 0, 0), "abc", 0))
        assertNull(ReadingProgressRules.normalize(BookProgress(0, -1, 0), "abc", 0))
        assertNull(ReadingProgressRules.normalize(BookProgress(0, 2, 0), "abc", 1))
    }

    @Test
    fun normalizeKeepsValidBodyOffsetAndClampsToBodyLength() {
        assertEquals(
            BookProgress(0, 0, 3),
            ReadingProgressRules.normalize(BookProgress(0, 0, 3), "abcdef", 0),
        )
        assertEquals(
            BookProgress(0, 0, 6),
            ReadingProgressRules.normalize(BookProgress(0, 0, 99), "abcdef", 0),
        )
        assertEquals(
            BookProgress(0, 0, 0),
            ReadingProgressRules.normalize(BookProgress(0, 0, -5), "abcdef", 0),
        )
    }

    @Test
    fun normalizeDoesNotSplitSurrogatePairs() {
        val body = "a\uD83D\uDE00b"
        assertEquals(
            BookProgress(0, 0, 1),
            ReadingProgressRules.normalize(BookProgress(0, 0, 2), body, 0),
        )
        assertEquals(
            BookProgress(0, 0, 1),
            ReadingProgressRules.normalize(BookProgress(0, 0, 1), body, 0),
        )
        assertEquals(
            BookProgress(0, 0, 3),
            ReadingProgressRules.normalize(BookProgress(0, 0, 3), body, 0),
        )
    }

    @Test
    fun normalizeZeroesOffsetForImageBlocks() {
        assertEquals(
            BookProgress(0, 1, 0),
            ReadingProgressRules.normalize(BookProgress(0, 1, 12), "abc", 1),
        )
        assertEquals(
            BookProgress(2, 3, 0),
            ReadingProgressRules.normalize(BookProgress(2, 3, 88), "abc", 3),
        )
    }
}
