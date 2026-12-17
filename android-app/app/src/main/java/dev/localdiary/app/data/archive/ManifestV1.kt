package dev.localdiary.app.data.archive

import dev.localdiary.app.domain.DraftRules
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object ArchiveLimits {
    const val ZIP = 2L shl 30
    const val TOTAL = 3L shl 30
    const val RECORDS = 256L shl 20
    const val LINE = 512 * 1024
    const val MANIFEST = 64 * 1024
    const val ASSETS = 50_000
}

@Serializable
internal data class ManifestV1(
    val format: String,
    val version: Int,
    @SerialName("exported_ms") val exportedMs: Long,
    val counts: Map<String, Int>,
    @SerialName("records_bytes") val recordsBytes: Long,
    @SerialName("records_sha256") val recordsSha256: String,
) {
    fun validate() {
        verify(format == "local-diary" && version in 1..2)
        verify(DraftRules.digest.matches(recordsSha256))
        verify(counts.keys == Table.entries.map { it.wireName }.toSet())
        verify(counts.values.all { it >= 0 })
        verify(recordsBytes in 0..ArchiveLimits.RECORDS &&
            counts.getValue("asset") <= ArchiveLimits.ASSETS, ArchiveIssue.LIMIT)
    }

    fun encode(): ByteArray {
        validate()
        return Json.encodeToString(serializer(), this).toByteArray(Charsets.UTF_8)
    }
}

internal fun ByteArray.utf8(): String = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (_: CharacterCodingException) {
    throw ArchiveRejected(ArchiveIssue.INVALID)
}

internal fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }

/** A single pass over raw bytes, including every final LF. Caller owns both streams. */
internal class RecordStream(private val exportedMs: Long, private val version: Int = 2) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val counts = Table.entries.associate { it.wireName to 0 }.toMutableMap()
    private var bytes = 0L
    private var last: RecordKey? = null

    private fun accept(record: RecordV1, line: ByteArray) {
        verify(line.size < ArchiveLimits.LINE && bytes + line.size + 1 <= ArchiveLimits.RECORDS,
            ArchiveIssue.LIMIT)
        val key = record.checkedKey()
        last?.let { verify(it < key, ArchiveIssue.RELATION) }
        last = key
        val name = record.table.wireName
        counts[name] = counts.getValue(name) + 1
        if (record is AssetV1) verify(counts.getValue(name) <= ArchiveLimits.ASSETS, ArchiveIssue.LIMIT)
        bytes += line.size + 1
        digest.update(line)
        digest.update(10.toByte())
    }

    suspend fun write(record: RecordV1, output: OutputStream) {
        currentCoroutineContext().ensureActive()
        val line = ArchiveJson.encode(record, version)
        accept(record, line)
        output.write(line)
        output.write(10)
    }

    fun finish() = ManifestV1("local-diary", version, exportedMs, counts.toMap(), bytes, digest.hex())

    suspend fun read(input: InputStream, expected: ManifestV1, insert: suspend (RecordV1) -> Unit) {
        expected.validate()
        val buffer = ByteArray(32 * 1024)
        val line = ByteArrayOutputStream()
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            verify(bytes + line.size() + n <= expected.recordsBytes, ArchiveIssue.HASH)
            var start = 0
            for (i in 0 until n) {
                if (buffer[i] == 13.toByte()) throw ArchiveRejected(ArchiveIssue.INVALID)
                if (buffer[i] != 10.toByte()) continue
                line.write(buffer, start, i - start)
                verify(line.size() < ArchiveLimits.LINE, ArchiveIssue.LIMIT)
                verify(line.size() > 0)
                val raw = line.toByteArray()
                val record = ArchiveJson.record(raw.utf8(), expected.version)
                accept(record, raw)
                insert(record)
                line.reset()
                start = i + 1
            }
            line.write(buffer, start, n - start)
            verify(line.size() < ArchiveLimits.LINE, ArchiveIssue.LIMIT)
        }
        verify(line.size() == 0)
        verify(finish() == expected, ArchiveIssue.HASH)
    }
}
