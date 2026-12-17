package dev.localdiary.app.data.archive

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArchiveCodecTest {
    private val id = "00000000-0000-4000-8000-000000000010"
    private val entry = DocumentV1(id, "ENTRY", "2028-02-29", 0, "Asia/Shanghai", "",
        "渡口 🌊\n\t纸页", null, null, 1, 4000, 2000, 3, null, null, null, null, null, null)
    private val json = ArchiveJson.encode(entry).utf8()
    private val empty = RecordStream(123).finish()

    private fun rejects(action: () -> Unit) {
        try {
            action()
            fail("expected archive rejection")
        } catch (_: ArchiveRejected) { }
    }

    @Test fun imageLayoutIsVersionedAndStrict() {
        val row = DocumentImageV1(id, 0, "a".repeat(64), 3, "海岸")
        val encoded = ArchiveJson.encode(row).utf8()
        assertEquals(row, ArchiveJson.record(encoded, 2))
        val legacy = encoded.substringBefore(",\"offset16\"") + "}}"
        assertEquals(row.copy(offset16 = null, caption = ""), ArchiveJson.record(legacy, 1))
        rejects { ArchiveJson.record(encoded, 1) }
        rejects { ArchiveJson.record(legacy, 2) }
    }

    @Test fun strictRecordTypesAndDuplicateKeys() {
        assertEquals(entry, ArchiveJson.record(json))
        val changes = listOf(
            "\"favorite\":1" to "\"favorite\":true",
            "\"favorite\":1" to "\"favorite\":\"1\"",
            "\"favorite\":1" to "\"favorite\":01",
            "\"favorite\":1" to "\"favorite\":1e0",
            "\"minute\":0" to "\"minute\":4294967296",
            "\"revision\":3" to "\"revision\":9223372036854775808",
            "\"created_ms\":4000" to "\"created_ms\":4000.0",
            "\"kind\":" to "\"kind\":\"ENTRY\",\"k\\u0069nd\":",
            "\"mood\":null," to "",
            "\"place\":null" to "\"extra\":null",
            "\"row\":" to "\"table\":\"document\",\"row\":",
            "\"document\"" to "\"other\"",
            "渡口" to "\\uD83C",
            "渡口" to "\t",
            "渡口" to "\\q",
        )
        for ((before, after) in changes) {
            assertTrue(json.contains(before))
            rejects { ArchiveJson.record(json.replace(before, after)) }
        }
        rejects { ArchiveJson.record(json + "{}") }
        rejects { ArchiveJson.record("\uFEFF$json") }
        rejects { ArchiveJson.record("{\"row\":" + "[".repeat(20000)) }
    }

    @Test fun manifestRequiresAllSixCountsAndIntegerFields() {
        val encoded = empty.encode().utf8()
        assertEquals(empty, ArchiveJson.manifest(encoded))
        for (bad in listOf(
            encoded.replace("\"asset\":0", "\"asset\":0,\"asset\":1"),
            encoded.replace("\"book\":0,", ""),
            encoded.replace("\"anchor\":0", "\"anchor\":-1"),
            encoded.replace("\"document\":0", "\"document\":false"),
            encoded.replace("\"asset\":0", "\"asset\":50001"),
            encoded.replace("\"exported_ms\":123", "\"exported_ms\":\"123\""),
            encoded.replace("\"records_bytes\":0", "\"records_bytes\":268435457"),
            encoded.replace("\"version\":2", "\"version\":3"),
            encoded.replace(empty.recordsSha256, "BAD"),
        )) {
            assertNotEquals(encoded, bad)
            rejects { ArchiveJson.manifest(bad) }
        }
    }

    @Test fun domainValidationAcceptsEmptyDraftAndStaleBaseButRejectsInvalidRows() {
        entry.checkedKey()
        entry.copy(kind = "DRAFT", favorite = 0, body = "", draftOf = id, baseRevision = 2).checkedKey()
        val invalid = listOf(
            entry.copy(diaryDate = "2027-02-29"), entry.copy(zoneId = "bad zone"),
            entry.copy(minute = 1440), entry.copy(body = "a\rb"), entry.copy(title = "a\tb"),
            entry.copy(body = "a".repeat(50001)), entry.copy(revision = 0), entry.copy(favorite = 2),
            entry.copy(draftOf = id), entry.copy(kind = "CHAPTER"), entry.copy(mood = "CALM "),
            entry.copy(id = id.uppercase().replace("4000", "1000")), entry.copy(place = " 港口"),
            BookV1(id, " ", "CLOTH", 1), BookV1(id, "山", "OTHER", 1),
            DocumentTagV1(id, "e\u0301"), DocumentImageV1(id, 9, "0".repeat(64)),
            AssetV1("0".repeat(64), "image/png", 128, 2560, 2560),
            AnchorV1(id, "BOOKMARK", 0, 1, 1, 1),
        )
        for (row in invalid) rejects { row.checkedKey() }
    }

    @Test fun bytesIncludeFinalLfAndRoundTripAcrossBufferBoundaries() = runBlocking {
        val out = ByteArrayOutputStream()
        val stream = RecordStream(22)
        val rows = listOf(entry.copy(body = "帆".repeat(49998) + "🌊"),
            DocumentTagV1(id, "\uE000"), DocumentTagV1(id, "🌊"))
        for (row in rows) stream.write(row, out)
        val bytes = out.toByteArray()
        val manifest = stream.finish()
        assertEquals(10, bytes.last().toInt())
        assertEquals(bytes.size.toLong(), manifest.recordsBytes)
        assertEquals(MessageDigest.getInstance("SHA-256").apply { update(bytes) }.hex(), manifest.recordsSha256)
        val read = mutableListOf<RecordV1>()
        RecordStream(22).read(bytes.inputStream(), manifest) { read.add(it) }
        assertEquals(rows, read)
        RecordStream(123).read(byteArrayOf().inputStream(), empty) { fail("expected no rows") }
    }

    @Test fun rejectsMalformedOrOutOfOrderNdjsonEvenWithCorrectHash() {
        val valid = "$json\n".toByteArray()
        val invalid = listOf(valid + valid, valid + 10.toByte(), json.toByteArray(),
            "$json\r\n".toByteArray(), byteArrayOf(-64, -128, 10),
            ByteArray(ArchiveLimits.LINE) { 32 } + 10.toByte(),
            ArchiveJson.encode(DocumentTagV1(id, "夏")) + 10.toByte() + valid)
        for (bytes in invalid) {
            val manifest = empty.copy(recordsBytes = bytes.size.toLong(),
                recordsSha256 = MessageDigest.getInstance("SHA-256").apply { update(bytes) }.hex())
            var inserted = 0
            rejects { runBlocking { RecordStream(123).read(bytes.inputStream(), manifest) { inserted++ } } }
            assertTrue(inserted < 2)
        }
    }
}
