package dev.localdiary.app.domain

import java.text.Normalizer

object MetadataRules {
    const val MAX_TAGS = 10
    const val MAX_QUERY = 100
    val moods = listOf("CALM", "HAPPY", "EXCITED", "TIRED", "SAD", "OTHER")

    fun validLine(value: String, max: Int) = value.length <= max &&
        !EntryRules.hasSingleLineForbidden(value) && !EntryRules.hasUnpairedSurrogate(value)

    fun place(raw: String?) = raw?.trim()?.ifEmpty { null }

    // Strip the prefix only when accepting user input. A stored "#a" may come from "##a".
    fun tag(raw: String) = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC).removePrefix("#").trim()

    // SQLite BINARY compares UTF-8 bytes. Kotlin's UTF-16 order differs for supplementary characters.
    internal val binary = Comparator<String> { a, b ->
        var i = 0
        while (i < a.length && i < b.length) {
            val left = a.codePointAt(i)
            val right = b.codePointAt(i)
            if (left != right) return@Comparator left.compareTo(right)
            i += Character.charCount(left)
        }
        a.length.compareTo(b.length)
    }

    fun sortedTags(tags: List<String>) = tags.distinct().sortedWith(binary)

    fun valid(mood: String?, place: String?, tags: List<String>) =
        (mood == null || mood in moods) &&
            (place == null || (place == MetadataRules.place(place) && validLine(place, 80))) &&
            tags.size <= MAX_TAGS && tags.distinct().size == tags.size &&
            tags.all { it.isNotEmpty() && it == it.trim() && validLine(it, 24) &&
                Normalizer.isNormalized(it, Normalizer.Form.NFC) }
}
