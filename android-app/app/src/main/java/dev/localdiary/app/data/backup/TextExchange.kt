package dev.localdiary.app.data.backup

import dev.localdiary.app.domain.EntryRules
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Pure TXT rules shared by file import, file export and unit tests. */
object TextExchange {
    const val MAX_IMPORT_BYTES = 256 * 1024

    enum class Failure {
        TOO_LARGE,
        INVALID_ENCODING,
        EMPTY,
        TOO_LONG,
        INVALID_CHARACTERS,
    }

    class Rejected(val failure: Failure) : Exception(failure.name)

    private val nameTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** Reads at most [MAX_IMPORT_BYTES]; never trusts a provider's declared size. */
    fun readBounded(input: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_IMPORT_BYTES) throw Rejected(Failure.TOO_LARGE)
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    fun parseImport(input: InputStream): String {
        val bytes = readBounded(input)
        val offset = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) 3 else 0
        if (offset == bytes.size) throw Rejected(Failure.EMPTY)
        val raw = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
                .toString()
        } catch (_: CharacterCodingException) {
            throw Rejected(Failure.INVALID_ENCODING)
        }
        val normalized = EntryRules.normalizeLineEndings(raw)
        if (normalized.all { it.isWhitespace() || it == '\uFEFF' }) throw Rejected(Failure.EMPTY)
        if (normalized.length > EntryRules.MAX_BODY_LENGTH) throw Rejected(Failure.TOO_LONG)
        if (normalized.contains('\u0000') || EntryRules.hasUnpairedSurrogate(normalized)) {
            throw Rejected(Failure.INVALID_CHARACTERS)
        }
        return normalized
    }

    /** A file name can prefill the title only when it already satisfies the title rules. */
    fun titleFromFileName(name: String?): String {
        val clean = name?.substringAfterLast('/')?.substringAfterLast('\\') ?: return ""
        val base = if ('.' in clean) clean.substringBeforeLast('.') else clean
        if (base.isBlank() || base.length > EntryRules.MAX_TITLE_LENGTH) return ""
        if (EntryRules.hasSingleLineForbidden(base) ||
            EntryRules.hasUnpairedSurrogate(base) ||
            base.contains('\u0000')
        ) return ""
        return base
    }

    fun encodeBody(body: String): ByteArray =
        EntryRules.normalizeLineEndings(body).toByteArray(Charsets.UTF_8)

    fun backupFileName(local: LocalDateTime): String =
        "Diary-${nameTime.format(local)}.zip"

    fun entryFileName(local: LocalDateTime): String =
        "Entry-${nameTime.format(local)}.txt"
}
