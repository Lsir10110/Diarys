package dev.localdiary.app.feature.reader

import dev.localdiary.app.domain.model.BookProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderContinuousRulesTest {
    private val metrics = ReaderContinuousMetrics(
        ordinal = 2,
        bodyLength = 12,
        titleBlockHeightPx = 100,
        lines = listOf(
            ContinuousLine(starts = listOf(0, 4), heights = listOf(20, 20)),
            ContinuousLine(starts = listOf(8), heights = listOf(25)),
        ),
        imageCount = 2,
        imageBlockHeightPx = 300,
    )

    @Test
    fun continuousModeWhenHeightCannotFitOneLineOrScreenReaderIsOn() {
        assertFalse(ReaderContinuousRules.usesContinuous(120, 40, screenReaderEnabled = false))
        assertFalse(ReaderContinuousRules.usesContinuous(40, 40, screenReaderEnabled = false))
        assertTrue(ReaderContinuousRules.usesContinuous(39, 40, screenReaderEnabled = false))
        assertTrue(ReaderContinuousRules.usesContinuous(2000, 40, screenReaderEnabled = true))
    }

    @Test
    fun anchorFollowsTitleLinesAndImageBlocks() {
        assertEquals(BookProgress(2, 0, 0), ReaderContinuousRules.anchorAt(metrics, 0))
        assertEquals(BookProgress(2, 0, 0), ReaderContinuousRules.anchorAt(metrics, 99))
        assertEquals(BookProgress(2, 0, 0), ReaderContinuousRules.anchorAt(metrics, 100))
        assertEquals(BookProgress(2, 0, 4), ReaderContinuousRules.anchorAt(metrics, 120))
        assertEquals(BookProgress(2, 0, 8), ReaderContinuousRules.anchorAt(metrics, 140))
        assertEquals(BookProgress(2, 1, 0), ReaderContinuousRules.anchorAt(metrics, 165))
        assertEquals(BookProgress(2, 2, 0), ReaderContinuousRules.anchorAt(metrics, 465))
        assertEquals(BookProgress(2, 2, 0), ReaderContinuousRules.anchorAt(metrics, 10_000))
        assertEquals(765, ReaderContinuousRules.totalHeightPx(metrics))
    }

    @Test
    fun scrollOffsetRestoresTheLineContainingTheAnchor() {
        assertEquals(0, ReaderContinuousRules.scrollYForAnchor(metrics, null))
        assertEquals(0, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(1, 0, 4)))
        assertEquals(0, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 0, 0)))
        assertEquals(120, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 0, 4)))
        assertEquals(140, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 0, 8)))
        assertEquals(140, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 0, 12)))
        assertEquals(165, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 1, 0)))
        assertEquals(465, ReaderContinuousRules.scrollYForAnchor(metrics, BookProgress(2, 2, 0)))
    }

    @Test
    fun bookmarkIsFoundByThePageContainingItsAnchor() {
        val pages = listOf(
            ReaderPage(
                kind = ReaderPageKind.TITLE,
                anchor = BookProgress(0, 0, 0),
                textStartOffset = 0,
            ),
            ReaderPage(
                kind = ReaderPageKind.TEXT,
                anchor = BookProgress(0, 0, 50),
                textStartOffset = 50,
            ),
            ReaderPage(
                kind = ReaderPageKind.IMAGE,
                imageIndex = 0,
                anchor = BookProgress(0, 1, 0),
            ),
        )
        assertTrue(
            ReaderPagination.bookmarkOnPage(pages, 120, BookProgress(0, 0, 0), 0, 0),
        )
        assertFalse(
            ReaderPagination.bookmarkOnPage(pages, 120, BookProgress(0, 0, 0), 0, 1),
        )
        assertTrue(
            ReaderPagination.bookmarkOnPage(pages, 120, BookProgress(0, 0, 60), 0, 1),
        )
        assertTrue(
            ReaderPagination.bookmarkOnPage(pages, 120, BookProgress(0, 1, 0), 0, 2),
        )
        assertFalse(
            ReaderPagination.bookmarkOnPage(pages, 120, BookProgress(1, 0, 60), 0, 1),
        )
        assertFalse(ReaderPagination.bookmarkOnPage(pages, 120, null, 0, 0))
    }
}
