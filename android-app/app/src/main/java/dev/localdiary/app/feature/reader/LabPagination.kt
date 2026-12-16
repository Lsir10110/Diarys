package dev.localdiary.app.feature.reader

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

data class LabStyles(
    val title: TextStyle,
    val date: TextStyle,
    val body: TextStyle,
    val coverTitle: TextStyle,
    val coverSubtitle: TextStyle,
    val coverHint: TextStyle,
)

sealed interface LabPage {
    val id: String
}

data class CoverLabPage(
    override val id: String,
    val titleLayout: TextLayoutResult,
    val subtitleLayout: TextLayoutResult,
    val hintLayout: TextLayoutResult,
) : LabPage

data class TextLabPage(
    override val id: String,
    val chapterTitle: String,
    val dateLabel: String,
    val titleLayout: TextLayoutResult?,
    val dateLayout: TextLayoutResult?,
    val bodyLayout: TextLayoutResult,
) : LabPage

data class ImageLabPage(
    override val id: String,
    val image: ImageBitmap,
) : LabPage

data class LabPaginationConfig(
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val titleGapPx: Float,
    val dateGapPx: Float,
    val imageBitmap: ImageBitmap?,
)

/**
 * T03 page layout: text chapters are split by line boundaries so emoji and
 * mixed CJK/Latin runs are never cut in the middle of a grapheme.
 */
fun paginateLabPages(
    measurer: TextMeasurer,
    styles: LabStyles,
    samples: List<ReaderSample>,
    config: LabPaginationConfig,
): List<LabPage> {
    val width = config.contentWidthPx.coerceAtLeast(1)
    val height = config.contentHeightPx.coerceAtLeast(1)
    val pages = mutableListOf<LabPage>()

    val coverTitle = measurer.measure(
        text = "素记 · 翻页试验",
        style = styles.coverTitle,
        constraints = Constraints(maxWidth = width),
    )
    val coverSubtitle = measurer.measure(
        text = "T03 离线样本 / 折线反射与手势验证",
        style = styles.coverSubtitle,
        constraints = Constraints(maxWidth = width),
    )
    val coverHint = measurer.measure(
        text = "左/右 30% 点按翻页 · 中间点按显示或隐藏工具栏\n← 向左拖下一页 · 向右拖上一页",
        style = styles.coverHint,
        constraints = Constraints(maxWidth = width),
    )
    pages += CoverLabPage(
        id = "cover",
        titleLayout = coverTitle,
        subtitleLayout = coverSubtitle,
        hintLayout = coverHint,
    )

    var sampleIndex = 0
    for (sample in samples) {
        if (sample.imageOnly) continue
        sampleIndex++
        var chapterIndex = 0
        for (chapter in sample.chapters) {
            chapterIndex++
            val pagesBefore = pages.size
            var remaining = chapter.text.trim()
            var firstOnChapter = true
            while (remaining.isNotEmpty()) {
                val titleLayout = if (firstOnChapter) {
                    measurer.measure(
                        text = chapter.title,
                        style = styles.title,
                        constraints = Constraints(maxWidth = width),
                    )
                } else {
                    null
                }
                val dateLayout = if (firstOnChapter) {
                    measurer.measure(
                        text = chapter.dateLabel,
                        style = styles.date,
                        constraints = Constraints(maxWidth = width),
                    )
                } else {
                    null
                }
                val headerHeight = buildFloat {
                    if (titleLayout != null) {
                        add(titleLayout.size.height.toFloat())
                        add(config.titleGapPx)
                    }
                    if (dateLayout != null) {
                        add(dateLayout.size.height.toFloat())
                        add(config.dateGapPx)
                    }
                }
                val available = (height.toFloat() - headerHeight).coerceAtLeast(1f)

                val probe = measurer.measure(
                    text = remaining,
                    style = styles.body,
                    constraints = Constraints(
                        maxWidth = width,
                        maxHeight = available.toInt().coerceAtLeast(1),
                    ),
                )
                if (probe.lineCount == 0) break
                var visibleLines = probe.lineCount
                while (visibleLines > 1 && probe.getLineBottom(visibleLines - 1) > available) {
                    visibleLines--
                }
                var end = probe.getLineEnd(visibleLines - 1, visibleEnd = false)
                if (end <= 0) end = probe.getLineEnd(0, visibleEnd = false)
                if (end <= 0) break

                val pageText = remaining.substring(0, end)
                val pageBodyLayout = measurer.measure(
                    text = pageText,
                    style = styles.body,
                    constraints = Constraints(maxWidth = width),
                )
                pages += TextLabPage(
                    id = "${sample.id}-ch$chapterIndex-${pages.size - pagesBefore}",
                    chapterTitle = chapter.title,
                    dateLabel = chapter.dateLabel,
                    titleLayout = titleLayout,
                    dateLayout = dateLayout,
                    bodyLayout = pageBodyLayout,
                )
                remaining = remaining.substring(end).trimStart('\n')
                firstOnChapter = false
            }
        }
    }

    val image = config.imageBitmap
    if (image != null) {
        pages += ImageLabPage(id = "image-only", image = image)
    }
    return pages
}

private inline fun buildFloat(block: MutableList<Float>.() -> Unit): Float {
    val values = mutableListOf<Float>()
    values.block()
    return values.sum()
}
