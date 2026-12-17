package dev.localdiary.app.feature.reader

import dev.localdiary.app.domain.model.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class InlineLayoutTest {
    @Test fun photosAtSameOffsetKeepTextAndImageAnchors() {
        val chapter = ReadingChapter("id", 0, "", "甲乙", LocalDate.of(2026, 1, 1), 0,
            listOf("a", "b"), List(2) { ImagePlacement(1) })
        val flow = chapter.flow()
        assertEquals(listOf(0 to 1, 1 to 2), flow.ranges)
        val lines = flow.ranges.map { LogicalLineMetrics(listOf(it.first), listOf(20)) }
        val pages = ReaderPagination.paginate(30, 100, 2, 0, lines, flow.imageBeforeLine)
        assertEquals(listOf(0, 1, 2, 0), pages.map { it.anchor.block })
        val metrics = ReaderContinuousMetrics(0, 2, 30,
            lines.map { ContinuousLine(it.starts, it.heights) }, 2, 60, flow.imageBeforeLine)
        for ((i, y) in listOf(0, 50, 110, 170).withIndex()) {
            val anchor = ReaderContinuousRules.anchorAt(metrics, y)
            assertEquals(pages[i].anchor, anchor)
            assertEquals(i, ReaderPagination.resolvePage(pages, 2, anchor))
            assertEquals(y, ReaderContinuousRules.scrollYForAnchor(metrics, anchor))
        }
    }
}
