package dev.localdiary.app.feature.reader

import dev.localdiary.app.domain.model.BookProgress

enum class ReaderPageKind { TITLE, TEXT, IMAGE }

data class ReaderLineSlice(
    val logicalLine: Int,
    val startVisualLine: Int,
    val lineCount: Int,
)

data class ReaderPage(
    val kind: ReaderPageKind,
    val slices: List<ReaderLineSlice> = emptyList(),
    val imageIndex: Int? = null,
    val anchor: BookProgress,
    val textStartOffset: Int? = null,
)

/** Heights and UTF-16 start offsets of the visual lines of one logical body line. */
data class LogicalLineMetrics(
    val starts: List<Int>,
    val heights: List<Int>,
)

/**
 * Text flows under the title. An inline photo ends the current text page and
 * gets its own page. Every step consumes at least one visual line, one
 * image block or ends, and no visual line is repeated.
 */
object ReaderPagination {
    fun paginate(
        titleBlockHeightPx: Int,
        contentHeightPx: Int,
        imageCount: Int,
        ordinal: Int,
        lines: List<LogicalLineMetrics>,
        imageBeforeLine: List<Int> = emptyList(),
    ): List<ReaderPage> {
        val pageHeight = contentHeightPx.coerceAtLeast(1)
        val visualLines = ArrayList<Pair<Int, Int>>()
        lines.forEachIndexed { logical, line ->
            for (visual in line.heights.indices) visualLines += logical to visual
        }
        var cursor = 0
        val pages = ArrayList<ReaderPage>()

        var image = 0
        fun atImage() = image < imageCount &&
            (imageBeforeLine.getOrNull(image) ?: lines.size) <= (visualLines.getOrNull(cursor)?.first ?: lines.size)
        val firstSlices = ArrayList<ReaderLineSlice>()
        var used = titleBlockHeightPx.coerceAtLeast(0)
        while (cursor < visualLines.size && !atImage()) {
            val (logical, visual) = visualLines[cursor]
            val height = lines[logical].heights[visual]
            if (used + height > pageHeight) break
            appendSlice(firstSlices, logical, visual)
            used += height
            cursor++
        }
        pages += ReaderPage(
            kind = ReaderPageKind.TITLE,
            slices = firstSlices,
            anchor = BookProgress(ordinal, 0, 0),
            textStartOffset = firstSlices.firstOrNull()?.let {
                lines[it.logicalLine].starts[it.startVisualLine]
            },
        )

        while (cursor < visualLines.size || image < imageCount) {
            if (atImage()) {
                pages += ReaderPage(ReaderPageKind.IMAGE, imageIndex = image,
                    anchor = BookProgress(ordinal, image + 1, 0))
                image++
                continue
            }
            val slices = ArrayList<ReaderLineSlice>()
            var pageUsed = 0
            while (cursor < visualLines.size && !atImage()) {
                val (logical, visual) = visualLines[cursor]
                val height = lines[logical].heights[visual]
                if (slices.isNotEmpty() && pageUsed + height > pageHeight) break
                appendSlice(slices, logical, visual)
                pageUsed += height
                cursor++
                if (pageUsed >= pageHeight) break
            }
            val first = slices.first()
            val start = lines[first.logicalLine].starts[first.startVisualLine]
            pages += ReaderPage(
                kind = ReaderPageKind.TEXT,
                slices = slices,
                anchor = BookProgress(ordinal, 0, start),
                textStartOffset = start,
            )
        }

        return pages
    }

    /**
     * Resolves an anchor to a page index. Image blocks map to their exclusive
     * image page; a body offset maps to the last text page starting at or
     * before the offset (page boundaries choose the later page, the body end
     * stays on the last text page). The title area without body shares (0,0).
     */
    fun resolvePage(pages: List<ReaderPage>, bodyLength: Int, anchor: BookProgress?): Int {
        if (pages.isEmpty()) return 0
        if (anchor == null) return 0
        if (anchor.block > 0) {
            val image = pages.indexOfFirst {
                it.kind == ReaderPageKind.IMAGE && it.imageIndex == anchor.block - 1
            }
            if (image >= 0) return image
            return pages.indexOfLast { it.kind != ReaderPageKind.IMAGE }.takeIf { it >= 0 } ?: 0
        }
        val offset = anchor.offset16.coerceIn(0, bodyLength.coerceAtLeast(0))
        var resolved = -1
        for (index in pages.indices) {
            val start = pages[index].textStartOffset ?: continue
            if (start <= offset) resolved = index
        }
        if (resolved >= 0) return resolved
        return pages.indexOfFirst { it.textStartOffset != null }.takeIf { it >= 0 } ?: 0
    }

    /**
     * Whether the stored BOOKMARK anchor lies on the given page of the current
     * chapter. A bookmark is independent of PROGRESS and is compared by the
     * page that contains it, so reflow after a font or size change still finds
     * the marked content.
     */
    fun bookmarkOnPage(
        pages: List<ReaderPage>,
        bodyLength: Int,
        bookmark: BookProgress?,
        chapterOrdinal: Int,
        pageIndex: Int,
    ): Boolean {
        if (bookmark == null || bookmark.ordinal != chapterOrdinal || pages.isEmpty()) return false
        return resolvePage(pages, bodyLength, bookmark) == pageIndex
    }

    private fun appendSlice(slices: MutableList<ReaderLineSlice>, logical: Int, visual: Int) {
        val last = slices.lastOrNull()
        if (last != null && last.logicalLine == logical && last.startVisualLine + last.lineCount == visual) {
            slices[slices.lastIndex] = last.copy(lineCount = last.lineCount + 1)
        } else {
            slices += ReaderLineSlice(logical, visual, 1)
        }
    }
}
