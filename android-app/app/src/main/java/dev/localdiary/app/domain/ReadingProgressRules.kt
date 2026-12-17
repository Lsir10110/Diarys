package dev.localdiary.app.domain

import dev.localdiary.app.domain.model.BookProgress

/**
 * Anchor rules from docs/05-reader.md:
 * block=0 is the chapter body and offset16 is a UTF-16 boundary;
 * block=1.. is image position+1 and offset16 is always 0.
 */
object ReadingProgressRules {
    fun normalize(progress: BookProgress, body: String, imageCount: Int): BookProgress? {
        if (progress.ordinal < 0 || progress.block < 0 || progress.block > imageCount) return null
        if (progress.block > 0) {
            return BookProgress(progress.ordinal, progress.block, 0)
        }
        var offset = progress.offset16.coerceIn(0, body.length)
        if (offset in 1 until body.length) {
            val before = body[offset - 1]
            val at = body[offset]
            if (before.isHighSurrogate() && at.isLowSurrogate()) offset -= 1
        }
        return BookProgress(progress.ordinal, 0, offset)
    }
}
