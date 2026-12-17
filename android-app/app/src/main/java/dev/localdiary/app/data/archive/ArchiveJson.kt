package dev.localdiary.app.data.archive

import dev.localdiary.app.domain.EntryRules
import java.io.IOException
import kotlinx.serialization.json.*

internal enum class ArchiveIssue { INVALID, VERSION, LIMIT, HASH, RELATION, IMAGE }

internal class ArchiveRejected(val issue: ArchiveIssue) : IOException(issue.name)

internal fun verify(ok: Boolean, issue: ArchiveIssue = ArchiveIssue.INVALID) {
    if (!ok) throw ArchiveRejected(issue)
}

/**
 * V1 only uses two levels of objects, JSON strings, integers and null. Check duplicate
 * decoded keys before constructing a JsonObject. Never expose parser diagnostics with diary text.
 */
private class ObjectReader(private val text: String) {
    private var index = 0
    private fun peek() = text.getOrNull(index)
    private fun take(ch: Char): Boolean {
        if (peek() != ch) return false
        index++
        return true
    }
    private fun space() {
        while (peek() == ' ' || peek() == '\t' || peek() == '\n' || peek() == '\r') index++
    }

    private fun string(): String {
        val start = index
        verify(take('"'))
        while (!take('"')) {
            verify(index < text.length && text[index] >= ' ')
            if (take('\\')) {
                verify(index < text.length && text[index] in "\"\\/bfnrtu")
                if (take('u')) {
                    repeat(4) { verify(index < text.length && text[index++] in "0123456789abcdefABCDEF") }
                } else index++
            } else index++
        }
        val decoded = Json.decodeFromString<String>(text.substring(start, index))
        verify(!EntryRules.hasUnpairedSurrogate(decoded))
        return decoded
    }

    private fun number(): JsonPrimitive {
        val start = index
        take('-')
        if (!take('0')) {
            verify(index < text.length && text[index] in '1'..'9')
            while (index < text.length && text[index] in '0'..'9') index++
        }
        val value = text.substring(start, index).toLongOrNull() ?: throw ArchiveRejected(ArchiveIssue.INVALID)
        return JsonPrimitive(value)
    }

    private fun obj(nested: Boolean): JsonObject {
        verify(take('{'))
        val map = linkedMapOf<String, JsonElement>()
        do {
            space()
            val name = string()
            verify(name !in map && map.size < 20)
            space()
            verify(take(':'))
            space()
            map[name] = when (peek()) {
                '{' -> { verify(!nested); obj(true) }
                '"' -> JsonPrimitive(string())
                'n' -> {
                    verify(text.startsWith("null", index))
                    index += 4
                    JsonNull
                }
                else -> number()
            }
            space()
        } while (take(','))
        verify(take('}'))
        return JsonObject(map)
    }

    fun read(): JsonObject {
        space()
        val value = obj(false)
        space()
        verify(index == text.length)
        return value
    }
}

internal object ArchiveJson {
    private inline fun <T> parse(block: () -> T): T = try {
        block()
    } catch (_: IllegalArgumentException) {
        throw ArchiveRejected(ArchiveIssue.INVALID)
    }

    fun manifest(text: String): ManifestV1 = parse {
        val obj = ObjectReader(text).read()
        verify(obj["format"] == JsonPrimitive("local-diary"))
        val version = obj["version"] as? JsonPrimitive
        verify(version != null && !version.isString && version.longOrNull != null)
        verify(version == JsonPrimitive(1) || version == JsonPrimitive(2), ArchiveIssue.VERSION)
        val value = Json.decodeFromJsonElement<ManifestV1>(obj)
        verify(Json.encodeToJsonElement(value) == obj)
        value.validate()
        value
    }

    private val imageJson = Json { encodeDefaults = true }

    fun record(text: String, version: Int = 2): RecordV1 = parse {
        val obj = ObjectReader(text).read()
        verify(obj.size == 2)
        val row = obj["row"] as? JsonObject ?: throw ArchiveRejected(ArchiveIssue.INVALID)
        val result: RecordV1 = when (obj["table"]) {
            JsonPrimitive("book") -> Json.decodeFromJsonElement<BookV1>(row)
            JsonPrimitive("asset") -> Json.decodeFromJsonElement<AssetV1>(row)
            JsonPrimitive("document") -> Json.decodeFromJsonElement<DocumentV1>(row)
            JsonPrimitive("document_tag") -> Json.decodeFromJsonElement<DocumentTagV1>(row)
            JsonPrimitive("document_image") -> Json.decodeFromJsonElement<DocumentImageV1>(row)
            JsonPrimitive("anchor") -> Json.decodeFromJsonElement<AnchorV1>(row)
            else -> throw ArchiveRejected(ArchiveIssue.INVALID)
        }
        // Reject implicit conversions (e.g. quoted integers) and missing nullable columns.
        if (result is DocumentImageV1) {
            verify(("offset16" in row && "caption" in row) == (version == 2), ArchiveIssue.VERSION)
            val fields = imageJson.encodeToJsonElement(result).jsonObject
            verify(row == if (version == 2) fields else fields - listOf("offset16", "caption"))
        } else verify(result.fields() == row)
        result
    }

    fun encode(record: RecordV1, version: Int = 2): ByteArray = buildJsonObject {
        put("table", record.table.wireName)
        put("row", if (record is DocumentImageV1 && version == 2) imageJson.encodeToJsonElement(record) else record.fields())
    }.toString().toByteArray(Charsets.UTF_8)
}
