package dev.localdiary.app.feature.reader

/**
 * Virtual turn slots for the reader. A chapter with N pages is laid out inside
 * N + 2 slots so a drag can show the paper on the other side of the chapter
 * boundary:
 *
 *  - slot 0       previous boundary: previous chapter's last page, or the cover
 *  - slots 1..N   this chapter's pages, in order
 *  - slot N + 1   next boundary: next chapter's first page, or the end page
 *
 * The page indices stay local to a chapter; only the turn playback works on
 * virtual slots. A confirmed move to slot 0 or N + 1 triggers the existing
 * chapter transition in [ReaderViewModel].
 */
object ReaderTurnModel {
    fun virtualCount(chapterPageCount: Int): Int = chapterPageCount.coerceAtLeast(1) + 2

    fun virtualIndex(chapterPageIndex: Int): Int = chapterPageIndex.coerceAtLeast(0) + 1

    fun chapterPageIndex(virtualIndex: Int, chapterPageCount: Int): Int? =
        if (virtualIndex in 1..chapterPageCount) virtualIndex - 1 else null

    fun isPreviousBoundary(virtualIndex: Int): Boolean = virtualIndex <= 0

    fun isNextBoundary(virtualIndex: Int, chapterPageCount: Int): Boolean =
        virtualIndex >= chapterPageCount.coerceAtLeast(1) + 1

    fun isBoundary(virtualIndex: Int, chapterPageCount: Int): Boolean =
        isPreviousBoundary(virtualIndex) || isNextBoundary(virtualIndex, chapterPageCount)

    fun initialVirtualIndex(chapterPageIndex: Int, chapterPageCount: Int): Int {
        val last = (chapterPageCount.coerceAtLeast(1)) - 1
        return virtualIndex(chapterPageIndex.coerceIn(0, last))
    }
}
