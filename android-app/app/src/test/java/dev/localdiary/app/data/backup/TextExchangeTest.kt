package dev.localdiary.app.data.backup

import java.io.ByteArrayInputStream
import java.time.LocalDateTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextExchangeTest {
    private fun bytes(text: String) = ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))

    private fun rejected(input: ByteArrayInputStream): TextExchange.Failure {
        val exception = assertThrows(TextExchange.Rejected::class.java) { TextExchange.parseImport(input) }
        return exception.failure
    }

    @Test
    fun parseImportAcceptsBomAndNormalizesLineEndings() {
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "第一行\r\n第二行\r第三行".toByteArray(Charsets.UTF_8)
        assertEquals("第一行\n第二行\n第三行", TextExchange.parseImport(ByteArrayInputStream(withBom)))
    }

    @Test
    fun parseImportRejectsBlankAndBomOnlyFiles() {
        assertEquals(TextExchange.Failure.EMPTY, rejected(bytes("")))
        assertEquals(TextExchange.Failure.EMPTY, rejected(bytes(" \r\n\t")))
        assertEquals(
            TextExchange.Failure.EMPTY,
            rejected(ByteArrayInputStream(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))),
        )
        assertEquals(TextExchange.Failure.EMPTY, rejected(bytes("\uFEFF\uFEFF")))
        assertEquals("a\uFEFFb", TextExchange.parseImport(bytes("a\uFEFFb")))
    }

    @Test
    fun parseImportRejectsInvalidUtf8() {
        val invalid = byteArrayOf('a'.code.toByte(), 0xC3.toByte(), 0x28)
        assertEquals(TextExchange.Failure.INVALID_ENCODING, rejected(ByteArrayInputStream(invalid)))
    }

    @Test
    fun parseImportRejectsMoreThan256KiBEvenWhenStreamIsLonger() {
        val data = ByteArray(TextExchange.MAX_IMPORT_BYTES + 1) { 'a'.code.toByte() }
        assertEquals(TextExchange.Failure.TOO_LARGE, rejected(ByteArrayInputStream(data)))
    }

    @Test
    fun parseImportEnforcesBodyLimitAndRejectsNulCharacters() {
        assertEquals("a".repeat(50_000), TextExchange.parseImport(bytes("a".repeat(50_000))))
        assertEquals(TextExchange.Failure.TOO_LONG, rejected(bytes("a".repeat(50_001))))
        assertEquals(TextExchange.Failure.INVALID_CHARACTERS, rejected(bytes("a\u0000b")))
    }

    @Test
    fun titleFromFileNameOnlyPrefillsWhenItSatisfiesTitleRules() {
        assertEquals("MyDiary", TextExchange.titleFromFileName("MyDiary.txt"))
        assertEquals("MyDiary.backup", TextExchange.titleFromFileName("C:\\dir\\MyDiary.backup.png"))
        assertEquals("", TextExchange.titleFromFileName(".txt"))
        assertEquals("", TextExchange.titleFromFileName(""))
        assertEquals("", TextExchange.titleFromFileName("a".repeat(81) + ".txt"))
        assertEquals("", TextExchange.titleFromFileName("bad\ntitle.txt"))
        assertEquals("", TextExchange.titleFromFileName("\uD800.txt"))
    }

    @Test
    fun encodeBodyIsUtf8WithoutBomAndNormalizesLineEndings() {
        assertArrayEquals("甲\n乙".toByteArray(Charsets.UTF_8), TextExchange.encodeBody("甲\r\n乙"))
        assertTrue(!TextExchange.encodeBody("hello").contentEquals(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "hello".toByteArray(),
        ))
    }

    @Test
    fun suggestedNamesUseLocalTimestamp() {
        val local = LocalDateTime.of(2026, 12, 17, 9, 5, 7)
        assertEquals("Diary-20261217-090507.zip", TextExchange.backupFileName(local))
        assertEquals("Entry-20261217-090507.txt", TextExchange.entryFileName(local))
    }
}
