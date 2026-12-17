package dev.localdiary.app.feature.reader

import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.ReadingChapter
import kotlin.math.roundToInt

/** One measured logical body line in continuous reading, with UTF-16 starts and visual heights. */
data class ContinuousLine(
    val starts: List<Int>,
    val heights: List<Int>,
)

/**
 * Pure metrics of a chapter laid out as one vertical scroll (docs/05-reader.md
 * "连续滚动阅读" / screen-reader continuous mode). Order matches pagination:
 * date and title, followed by text and image blocks in document order.
 */
data class ReaderContinuousMetrics(
    val ordinal: Int,
    val bodyLength: Int,
    val titleBlockHeightPx: Int,
    val lines: List<ContinuousLine>,
    val imageCount: Int,
    val imageBlockHeightPx: Int,
    val imageBeforeLine: List<Int> = emptyList(),
)

object ReaderContinuousRules {
    /**
     * Continuous reading is used when the reader is driven by a screen reader
     * (touch exploration) or the available content height cannot fit one line.
     */
    fun usesContinuous(
        contentHeightPx: Int,
        lineHeightPx: Int,
        screenReaderEnabled: Boolean,
    ): Boolean = screenReaderEnabled || contentHeightPx < lineHeightPx.coerceAtLeast(1)

    fun imageBlockHeightPx(contentWidthPx: Int): Int =
        (contentWidthPx.coerceAtLeast(1) * 0.75f).roundToInt().coerceAtLeast(1)

    fun buildMetrics(
        layout: ReaderChapterLayout,
        chapter: ReadingChapter,
        imageBlockHeightPx: Int,
        topPaddingPx: Int = 0,
    ): ReaderContinuousMetrics = ReaderContinuousMetrics(
        ordinal = chapter.ordinal,
        bodyLength = chapter.body.length,
        titleBlockHeightPx = layout.titleBlockHeightPx.coerceAtLeast(0) + topPaddingPx.coerceAtLeast(0),
        lines = layout.lines.map { line -> ContinuousLine(line.starts, line.heights) },
        imageCount = chapter.images.size.coerceAtLeast(0),
        imageBeforeLine = chapter.flow().imageBeforeLine,
        imageBlockHeightPx = imageBlockHeightPx.coerceAtLeast(1),
    )

    fun bodyHeightPx(metrics: ReaderContinuousMetrics): Int =
        metrics.lines.sumOf { line -> line.heights.sumOf { it.coerceAtLeast(1) } }

    fun totalHeightPx(metrics: ReaderContinuousMetrics): Int =
        metrics.titleBlockHeightPx + bodyHeightPx(metrics) +
            metrics.imageCount * metrics.imageBlockHeightPx

    private inline fun visit(metrics: ReaderContinuousMetrics, block: (Int, Int, Int, Int) -> Unit) {
        var y = metrics.titleBlockHeightPx
        var image = 0
        for (i in 0..metrics.lines.size) {
            while (image < metrics.imageCount && (metrics.imageBeforeLine.getOrNull(image) ?: metrics.lines.size) == i) {
                block(y, metrics.imageBlockHeightPx, ++image, 0)
                y += metrics.imageBlockHeightPx
            }
            val line = metrics.lines.getOrNull(i) ?: break
            for (visual in line.heights.indices) {
                val height = line.heights[visual].coerceAtLeast(1)
                block(y, height, 0, line.starts[visual])
                y += height
            }
        }
    }

    fun anchorAt(metrics: ReaderContinuousMetrics, scrollY: Int): BookProgress {
        if (scrollY < metrics.titleBlockHeightPx) return BookProgress(metrics.ordinal, 0, 0)
        var last = 0
        visit(metrics) { y, height, block, offset ->
            if (scrollY < y + height) return BookProgress(metrics.ordinal, block, offset)
            last = block
        }
        return BookProgress(metrics.ordinal, last, if (last == 0) metrics.bodyLength else 0)
    }

    fun scrollYForAnchor(metrics: ReaderContinuousMetrics, anchor: BookProgress?): Int {
        if (anchor == null || anchor.ordinal != metrics.ordinal) return 0
        if (anchor.block == 0 && anchor.offset16 <= 0) return 0
        var resolved = 0
        visit(metrics) { y, _, block, offset ->
            if (anchor.block > 0) {
                if (block > 0 && block == anchor.block.coerceAtMost(metrics.imageCount)) return y
            } else if (block == 0 && offset <= anchor.offset16) resolved = y
        }
        return resolved
    }
}
