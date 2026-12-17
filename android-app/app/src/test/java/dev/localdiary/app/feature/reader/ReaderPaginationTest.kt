package dev.localdiary.app.feature.reader

import dev.localdiary.app.domain.model.BookProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPaginationTest {
    private fun line(start: Int, visualCount: Int, height: Int = 100) = LogicalLineMetrics(
        starts = List(visualCount) { start + it },
        heights = List(visualCount) { height },
    )

    @Test
    fun titlePageFlowsBodyWhenItFitsWithoutExtraTextPage() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 400,
            imageCount = 0,
            ordinal = 2,
            lines = listOf(line(0, 2)),
        )
        assertEquals(1, pages.size)
        val page = pages.single()
        assertEquals(ReaderPageKind.TITLE, page.kind)
        assertEquals(listOf(ReaderLineSlice(0, 0, 2)), page.slices)
        assertEquals(0, page.textStartOffset)
        assertEquals(BookProgress(2, 0, 0), page.anchor)
    }

    @Test
    fun firstPagePushesBodyWhenTitleDoesNotFit() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 390,
            contentHeightPx = 400,
            imageCount = 0,
            ordinal = 0,
            lines = listOf(line(0, 1)),
        )
        assertEquals(listOf(ReaderPageKind.TITLE, ReaderPageKind.TEXT), pages.map { it.kind })
        assertTrue(pages[0].slices.isEmpty())
        assertNull(pages[0].textStartOffset)
        assertEquals(BookProgress(0, 0, 0), pages[0].anchor)
        assertEquals(listOf(ReaderLineSlice(0, 0, 1)), pages[1].slices)
        assertEquals(BookProgress(0, 0, 0), pages[1].anchor)
    }

    @Test
    fun longLineSplitsAcrossPagesWithoutRepeatingAnyVisualLine() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 300,
            imageCount = 0,
            ordinal = 1,
            lines = listOf(line(0, 8)),
        )
        assertEquals(listOf(ReaderPageKind.TITLE, ReaderPageKind.TEXT, ReaderPageKind.TEXT), pages.map { it.kind })
        val consumed = pages.flatMap { page ->
            page.slices.flatMap { slice ->
                (0 until slice.lineCount).map { slice.startVisualLine + it }
            }
        }
        assertEquals((0 until 8).toList(), consumed)
        assertEquals(
            listOf(ReaderLineSlice(0, 0, 2)),
            pages[0].slices,
        )
        assertEquals(listOf(ReaderLineSlice(0, 2, 3)), pages[1].slices)
        assertEquals(listOf(ReaderLineSlice(0, 5, 3)), pages[2].slices)
    }

    @Test
    fun eachImageGetsAnExclusivePageAfterTextInSourceOrder() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 400,
            imageCount = 3,
            ordinal = 4,
            lines = listOf(line(0, 1)),
        )
        // Title 100 + one line 100 fits in 400, so there is no extra text page.
        assertEquals(
            listOf(
                ReaderPageKind.TITLE,
                ReaderPageKind.IMAGE,
                ReaderPageKind.IMAGE,
                ReaderPageKind.IMAGE,
            ),
            pages.map { it.kind },
        )
        val images = pages.filter { it.kind == ReaderPageKind.IMAGE }
        assertEquals(listOf(0, 1, 2), images.map { it.imageIndex })
        assertEquals(
            listOf(BookProgress(4, 1, 0), BookProgress(4, 2, 0), BookProgress(4, 3, 0)),
            images.map { it.anchor },
        )
        assertTrue(images.all { it.slices.isEmpty() && it.textStartOffset == null })
    }

    @Test
    fun emptyBodyKeepsSingleTitlePageAndImagesFollow() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 400,
            imageCount = 1,
            ordinal = 0,
            lines = emptyList(),
        )
        assertEquals(listOf(ReaderPageKind.TITLE, ReaderPageKind.IMAGE), pages.map { it.kind })
        assertNull(pages[0].textStartOffset)
        assertEquals(BookProgress(0, 1, 0), pages[1].anchor)
    }

    @Test
    fun resolvePageChoosesLaterPageOnBoundaryAndLastTextPageAtBodyEnd() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 300,
            imageCount = 0,
            ordinal = 0,
            lines = listOf(line(0, 2), line(10, 2)),
        )
        // TITLE: visuals 0..1 (100 each, used 300); TEXT: line starts 10 and 20.
        assertEquals(listOf(0, 10), pages.map { it.textStartOffset })
        assertEquals(0, ReaderPagination.resolvePage(pages, 30, BookProgress(0, 0, 0)))
        assertEquals(0, ReaderPagination.resolvePage(pages, 30, BookProgress(0, 0, 9)))
        assertEquals(1, ReaderPagination.resolvePage(pages, 30, BookProgress(0, 0, 10)))
        assertEquals(1, ReaderPagination.resolvePage(pages, 30, BookProgress(0, 0, 30)))
        assertEquals(1, ReaderPagination.resolvePage(pages, 30, BookProgress(0, 0, 999)))
        assertEquals(0, ReaderPagination.resolvePage(pages, 30, null))
    }

    @Test
    fun resolvePageFindsImagePageAndFallsBackToLastTextPage() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 400,
            imageCount = 2,
            ordinal = 3,
            lines = listOf(line(0, 1)),
        )
        assertEquals(1, ReaderPagination.resolvePage(pages, 1, BookProgress(3, 1, 0)))
        assertEquals(2, ReaderPagination.resolvePage(pages, 1, BookProgress(3, 2, 0)))
        assertEquals(0, ReaderPagination.resolvePage(pages, 1, BookProgress(3, 5, 0)))
    }

    @Test
    fun resolvePageMapsTextAnchorOfPureImageChapterToTitlePage() {
        val pages = ReaderPagination.paginate(
            titleBlockHeightPx = 100,
            contentHeightPx = 400,
            imageCount = 1,
            ordinal = 0,
            lines = emptyList(),
        )
        assertEquals(0, ReaderPagination.resolvePage(pages, 0, BookProgress(0, 0, 0)))
        assertEquals(1, ReaderPagination.resolvePage(pages, 0, BookProgress(0, 1, 0)))
    }

    @Test
    fun splitLogicalLinesPreservesTrailingNewlineAndEmptyLines() {
        assertEquals(emptyList<Pair<Int, Int>>(), splitLogicalLines(""))
        assertEquals(listOf(0 to 1, 2 to 3, 4 to 4), splitLogicalLines("a\nb\n"))
        assertEquals(listOf(0 to 0, 1 to 1), splitLogicalLines("\n"))
        assertEquals(listOf(0 to 1, 2 to 2, 3 to 4), splitLogicalLines("a\n\nb"))
    }
}
