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
 * date + title block, every visual body line, then images one block each.
 */
data class ReaderContinuousMetrics(
    val ordinal: Int,
    val bodyLength: Int,
    val titleBlockHeightPx: Int,
    val lines: List<ContinuousLine>,
    val imageCount: Int,
    val imageBlockHeightPx: Int,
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
        imageBlockHeightPx = imageBlockHeightPx.coerceAtLeast(1),
    )

    fun bodyHeightPx(metrics: ReaderContinuousMetrics): Int =
        metrics.lines.sumOf { line -> line.heights.sumOf { it.coerceAtLeast(1) } }

    fun totalHeightPx(metrics: ReaderContinuousMetrics): Int =
        metrics.titleBlockHeightPx + bodyHeightPx(metrics) +
            metrics.imageCount * metrics.imageBlockHeightPx

    /** First visible content coordinate for a scroll offset. */
    fun anchorAt(metrics: ReaderContinuousMetrics, scrollY: Int): BookProgress {
        val y = scrollY.coerceAtLeast(0)
        if (y < metrics.titleBlockHeightPx) return BookProgress(metrics.ordinal, 0, 0)
        var position = metrics.titleBlockHeightPx
        for (line in metrics.lines) {
            for (visual in line.heights.indices) {
                val height = line.heights[visual].coerceAtLeast(1)
                if (y < position + height) {
                    return BookProgress(metrics.ordinal, 0, line.starts[visual])
                }
                position += height
            }
        }
        if (metrics.imageCount > 0) {
            val relative = (y - position).coerceAtLeast(0)
            val index = (relative / metrics.imageBlockHeightPx).coerceIn(0, metrics.imageCount - 1)
            return BookProgress(metrics.ordinal, index + 1, 0)
        }
        return BookProgress(metrics.ordinal, 0, metrics.bodyLength)
    }

    /** Scroll offset that brings the visual line containing [anchor] to the top. */
    fun scrollYForAnchor(metrics: ReaderContinuousMetrics, anchor: BookProgress?): Int {
        if (anchor == null || anchor.ordinal != metrics.ordinal) return 0
        if (anchor.block > 0) {
            if (metrics.imageCount == 0) return 0
            val index = (anchor.block - 1).coerceIn(0, metrics.imageCount - 1)
            return metrics.titleBlockHeightPx + bodyHeightPx(metrics) +
                index * metrics.imageBlockHeightPx
        }
        val offset = anchor.offset16.coerceIn(0, metrics.bodyLength)
        if (offset == 0) return 0
        var position = metrics.titleBlockHeightPx
        var resolved = -1
        for (line in metrics.lines) {
            for (visual in line.heights.indices) {
                if (line.starts[visual] <= offset) resolved = position
                position += line.heights[visual].coerceAtLeast(1)
            }
        }
        return if (resolved >= 0) resolved else 0
    }
}
