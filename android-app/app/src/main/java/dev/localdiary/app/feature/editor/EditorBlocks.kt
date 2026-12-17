package dev.localdiary.app.feature.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import dev.localdiary.app.domain.model.ImageInsertion
import dev.localdiary.app.domain.model.ImagePlacement

/** One editable run on either side of each photo. Newlines stay in the active IME session. */
class EditorBlocks {
    var fields by mutableStateOf(listOf(TextFieldState()))
        private set
    var focusAfterEdit by mutableStateOf<TextFieldState?>(null)
    var images by mutableStateOf(emptyList<String>())
        private set
    private var active = 0
    private var captions by mutableStateOf(emptyList<String>())

    val composing get() = fields.any { it.composition != null }
    val length get() = fields.sumOf { it.text.length }
    fun body() = fields.joinToString("") { it.text.toString() }
    fun focused(index: Int) { active = index }
    fun caption(index: Int) = captions[index]

    fun placements(): List<ImagePlacement> {
        var offset = 0
        return captions.mapIndexed { index, caption ->
            offset += fields[index].text.length
            ImagePlacement(offset, caption)
        }
    }

    fun restore(body: String, photos: List<String>, slots: List<ImagePlacement>) {
        images = photos
        val count = photos.size
        var start = 0
        fields = List(count + 1) { index ->
            val end = slots.getOrNull(index)?.offset(body) ?: body.length
            TextFieldState(body.substring(start, end)).also { start = end }
        }
        captions = List(count) { slots.getOrNull(it)?.caption.orEmpty() }
        active = count
        focusAfterEdit = null
    }

    fun target(): ImageInsertion {
        val field = fields[active]
        val text = field.text.toString()
        var cursor = field.selection.max
        if (cursor < text.length && text.getOrNull(cursor)?.isLowSurrogate() == true) cursor++
        return ImageInsertion(active, fields.take(active).sumOf { it.text.length } + cursor)
    }

    fun accepts(target: ImageInsertion): Boolean {
        if (target.index !in fields.indices) return false
        val at = target.offset16 - fields.take(target.index).sumOf { it.text.length }
        val text = fields[target.index].text
        return at in 0..text.length && text.getOrNull(at)?.isLowSurrogate() != true
    }

    fun insert(target: ImageInsertion, hash: String) {
        val index = target.index
        val at = target.offset16 - fields.take(index).sumOf { it.text.length }
        val text = fields[index].text.toString()
        val tail = TextFieldState(text.substring(at), TextRange.Zero)
        fields = fields.toMutableList().apply {
            this[index] = TextFieldState(text.substring(0, at))
            add(index + 1, tail)
        }
        images = images.toMutableList().apply { add(index, hash) }
        captions = captions.toMutableList().apply { add(index, "") }
        active = index + 1
        focusAfterEdit = tail
    }

    fun applySaved(photos: List<String>, slots: List<ImagePlacement>, removed: Int?) {
        images = photos
        captions = slots.map { it.caption }
        if (removed == null) return
        val left = fields[removed].text.toString()
        val joined = TextFieldState(left + fields[removed + 1].text, TextRange(left.length))
        fields = fields.toMutableList().apply {
            this[removed] = joined
            removeAt(removed + 1)
        }
        active = removed
        focusAfterEdit = joined
    }
}
