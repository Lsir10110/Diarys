package dev.localdiary.app.feature.reader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.ReadingChapter
import kotlin.math.roundToInt

data class MeasuredLogicalLine(
    val layout: TextLayoutResult?,
    val heights: List<Int>,
    val starts: List<Int>,
)

data class ReaderChapterLayout(
    val titleText: String,
    val titleLayout: TextLayoutResult,
    val dateLayout: TextLayoutResult,
    val titleOverflow: Boolean,
    val dateTitleGapPx: Int,
    val titleBlockHeightPx: Int,
    /** Title rectangle relative to the content area's top-left corner. */
    val titleBounds: Rect,
    val lines: List<MeasuredLogicalLine>,
    val pages: List<ReaderPage>,
    val captions: List<TextLayoutResult?> = emptyList(),
)

/** Measures one chapter with the real TextMeasurer and paginates its visual lines. */
fun buildChapterLayout(
    chapter: ReadingChapter,
    measurer: TextMeasurer,
    titleStyle: TextStyle,
    dateStyle: TextStyle,
    bodyStyle: TextStyle,
    contentWidthPx: Int,
    contentHeightPx: Int,
    dateTitleGapPx: Int,
    titleBodyGapPx: Int,
    emptyLineHeightPx: Int,
): ReaderChapterLayout {
    val width = contentWidthPx.coerceAtLeast(1)
    val titleText = EntryRules.displayTitle(chapter.title, chapter.body)
    val titleLayout = measurer.measure(
        text = AnnotatedString(titleText),
        style = titleStyle,
        overflow = TextOverflow.Ellipsis,
        softWrap = true,
        maxLines = 2,
        constraints = Constraints(maxWidth = width),
    )
    val dateText = DiaryDates.formatDate(chapter.diaryDate) + " · " + DiaryDates.formatMinute(chapter.minute)
    val dateLayout = measurer.measure(
        text = AnnotatedString(dateText),
        style = dateStyle,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        constraints = Constraints(maxWidth = width),
    )
    val titleOverflow = titleLayout.isLineEllipsized(titleLayout.lineCount - 1)
    val titleTop = dateLayout.size.height + dateTitleGapPx
    val titleBlockHeight = titleTop + titleLayout.size.height + titleBodyGapPx
    val titleBounds = Rect(
        left = 0f,
        top = titleTop.toFloat(),
        right = titleLayout.size.width.toFloat(),
        bottom = (titleTop + titleLayout.size.height).toFloat(),
    )
    val flow = chapter.flow()
    val lines = flow.ranges.map { (start, end) ->
        if (start == end) {
            MeasuredLogicalLine(
                layout = null,
                heights = listOf(emptyLineHeightPx.coerceAtLeast(1)),
                starts = listOf(start),
            )
        } else {
            val layout = measurer.measure(
                text = AnnotatedString(chapter.body.substring(start, end)),
                style = bodyStyle,
                overflow = TextOverflow.Clip,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                constraints = Constraints(maxWidth = width),
            )
            val starts = (0 until layout.lineCount).map { start + layout.getLineStart(it) }
            val heights = (0 until layout.lineCount).map {
                (layout.getLineBottom(it) - layout.getLineTop(it)).roundToInt().coerceAtLeast(1)
            }
            MeasuredLogicalLine(layout = layout, heights = heights, starts = starts)
        }
    }
    val pages = ReaderPagination.paginate(
        titleBlockHeightPx = titleBlockHeight,
        contentHeightPx = contentHeightPx,
        imageCount = chapter.images.size,
        imageBeforeLine = flow.imageBeforeLine,
        ordinal = chapter.ordinal,
        lines = lines.map { LogicalLineMetrics(starts = it.starts, heights = it.heights) },
    )
    return ReaderChapterLayout(
        titleText = titleText,
        titleLayout = titleLayout,
        dateLayout = dateLayout,
        titleOverflow = titleOverflow,
        dateTitleGapPx = dateTitleGapPx,
        titleBlockHeightPx = titleBlockHeight,
        titleBounds = titleBounds,
        lines = lines,
        pages = pages,
        captions = chapter.placements.map { placement ->
            placement.caption.takeIf { it.isNotEmpty() }?.let {
                measurer.measure(AnnotatedString(it), style = dateStyle, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = width))
            }
        },
    )
}

/**
 * Small LRU cache for measured chapter layouts (docs/05-reader.md §8: at most
 * three chapters in memory). Layouts are immutable so reusing them while
 * turning across a chapter boundary never shows stale pages.
 */
class ChapterLayoutCache(private val maxEntries: Int = 3) {
    private val entries = object : LinkedHashMap<String, ReaderChapterLayout>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReaderChapterLayout>?): Boolean =
            size > maxEntries
    }

    val size: Int get() = entries.size

    operator fun get(chapterId: String): ReaderChapterLayout? = entries[chapterId]

    operator fun contains(chapterId: String): Boolean = entries.containsKey(chapterId)

    fun getOrPut(chapterId: String, build: () -> ReaderChapterLayout): ReaderChapterLayout =
        entries[chapterId] ?: build().also { entries[chapterId] = it }

    fun clear() = entries.clear()
}

internal data class ChapterFlow(val ranges: List<Pair<Int, Int>>, val imageBeforeLine: List<Int>)

internal fun ReadingChapter.flow(): ChapterFlow {
    val ranges = mutableListOf<Pair<Int, Int>>()
    var start = 0
    fun appendText(end: Int) {
        for ((a, b) in splitLogicalLines(body.substring(start, end))) ranges.add(start + a to start + b)
        start = end
    }
    val positions = images.indices.map {
        appendText(placements.getOrNull(it)?.offset(body) ?: body.length)
        ranges.size
    }
    appendText(body.length)
    return ChapterFlow(ranges, positions)
}

/** Splits the body into logical lines, keeping each line's UTF-16 offsets. */
internal fun splitLogicalLines(body: String): List<Pair<Int, Int>> {
    if (body.isEmpty()) return emptyList()
    val result = ArrayList<Pair<Int, Int>>()
    var start = 0
    while (true) {
        val newline = body.indexOf('\n', start)
        if (newline < 0) {
            result += start to body.length
            break
        }
        result += start to newline
        start = newline + 1
    }
    return result
}
