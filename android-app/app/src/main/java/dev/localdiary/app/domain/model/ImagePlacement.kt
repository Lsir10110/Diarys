package dev.localdiary.app.domain.model

import dev.localdiary.app.domain.EntryRules

data class ImageInsertion(val index: Int, val offset16: Int)

fun DraftSnapshot.withImage(hash: String, target: ImageInsertion?): DraftSnapshot {
    val index = target?.index ?: images.size
    val slots = placements.ifEmpty { List(images.size) { ImagePlacement() } }
    return copy(
        images = images.toMutableList().apply { add(index, hash) },
        placements = slots.toMutableList().apply { add(index, ImagePlacement(target?.offset16)) },
    )
}

/** Null offset preserves the trailing gallery of legacy entries. Equal offsets use image order. */
data class ImagePlacement(val offset16: Int? = null, val caption: String = "") {
    fun offset(body: String): Int = offset16 ?: body.length

    fun valid(body: String): Boolean {
        val at = offset(body)
        return at in 0..body.length && body.getOrNull(at)?.isLowSurrogate() != true &&
            caption.length <= MAX_CAPTION && caption.none { it == '\u0000' || it == '\r' || it == '\n' } &&
            !EntryRules.hasUnpairedSurrogate(caption)
    }

    companion object {
        const val MAX_CAPTION = 120

        fun validAll(body: String, size: Int, placements: List<ImagePlacement>): Boolean =
            placements.isEmpty() || (placements.size == size && placements.all { it.valid(body) } &&
                placements.zipWithNext().all { (a, b) -> a.offset(body) <= b.offset(body) })
    }
}
