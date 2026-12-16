package dev.localdiary.app.data.archive

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Read the central directory and local stream in lockstep. ZipInputStream alone ignores the
 * directory, and looking up entries by name can silently collapse duplicate names.
 * V1 fits a single ZIP32 volume. Expected names always come from the protocol or validated rows.
 */
internal class ArchiveZip private constructor(
    private val directory: RandomAccessFile,
    private val zip: ZipInputStream,
    private val end: Long,
    private val start: Long,
    val count: Int,
) {
    private var remaining = count
    private var local = 0L
    private var total = 0L

    companion object {
        private fun RandomAccessFile.u16() = java.lang.Short.reverseBytes(readShort()).toInt() and 0xffff
        private fun RandomAccessFile.u32() = Integer.reverseBytes(readInt()).toLong() and 0xffffffffL

        suspend fun <T> read(file: File, consume: suspend (ArchiveZip) -> T): T =
            RandomAccessFile(file, "r").use { central ->
                val length = central.length()
                verify(length <= ArchiveLimits.ZIP, ArchiveIssue.LIMIT)
                verify(length >= 22)
                val tail = ByteArray(minOf(length, 65535L + 22).toInt())
                central.seek(length - tail.size)
                central.readFully(tail)
                val eocd = (tail.size - 22 downTo 0).firstOrNull { i ->
                    tail[i] == 0x50.toByte() && tail[i+1] == 0x4b.toByte() &&
                        tail[i+2] == 5.toByte() && tail[i+3] == 6.toByte() &&
                        (tail[i+20].toInt() and 255) + (tail[i+21].toInt() and 255) * 256 == tail.size - i - 22
                } ?: throw ArchiveRejected(ArchiveIssue.INVALID)
                val end = length - tail.size + eocd
                central.seek(end + 4)
                verify(central.u32() == 0L)
                val count = central.u16()
                verify(count == central.u16() && count >= 2)
                verify(count <= ArchiveLimits.ASSETS + 2, ArchiveIssue.LIMIT)
                val size = central.u32()
                val start = central.u32()
                verify(start + size == end)
                central.seek(start)
                ZipInputStream(file.inputStream().buffered()).use { zip ->
                    val reader = ArchiveZip(central, zip, end, start, count)
                    val result = consume(reader)
                    verify(reader.remaining == 0 && central.filePointer == end && reader.local == start)
                    result
                }
            }
    }

    suspend fun <T> entry(name: String, limit: Long, consume: suspend (InputStream) -> T): T {
        verify(remaining-- > 0)
        val header = ByteArray(46)
        directory.readFully(header)
        val fields = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        verify(fields.getInt(0) == 0x02014b50)
        val flags = fields.getShort(8).toInt()
        val method = fields.getShort(10).toInt()
        verify(flags and 0x080e.inv() == 0 && method in listOf(ZipEntry.STORED, ZipEntry.DEFLATED))
        val crc = fields.getInt(16).toLong() and 0xffffffffL
        val packed = fields.getInt(20).toLong() and 0xffffffffL
        val size = fields.getInt(24).toLong() and 0xffffffffL
        verify(size <= limit && total + size <= ArchiveLimits.TOTAL, ArchiveIssue.LIMIT)
        verify(fields.getShort(28).toInt() == name.length && fields.getShort(34).toInt() == 0)
        val attributes = fields.getInt(38)
        val type = (attributes ushr 16) and 0xf000
        verify(attributes and 0x10 == 0 && (type == 0 || type == 0x8000))
        verify(fields.getInt(42).toLong() == local)
        val expected = name.toByteArray(Charsets.US_ASCII)
        verify(ByteArray(name.length).also(directory::readFully).contentEquals(expected))
        val next = directory.filePointer + (fields.getShort(30).toInt() and 65535) +
            (fields.getShort(32).toInt() and 65535)
        verify(next <= end)
        directory.seek(local)
        verify(directory.u32() == 0x04034b50L)
        directory.seek(local + 6)
        verify(directory.u16() == flags && directory.u16() == method)
        directory.seek(local + 26)
        verify(directory.u16() == name.length)
        val extra = directory.u16()
        verify(ByteArray(name.length).also(directory::readFully).contentEquals(expected))
        local += 30 + name.length + extra + packed
        if (flags and 8 != 0) {
            directory.seek(local)
            val first = directory.u32()
            val hasSignature = first == 0x08074b50L
            verify((if (hasSignature) directory.u32() else first) == crc &&
                directory.u32() == packed && directory.u32() == size)
            local += if (hasSignature) 16 else 12
        }
        verify(local <= start)
        directory.seek(next)
        val item = zip.nextEntry ?: throw ArchiveRejected(ArchiveIssue.INVALID)
        verify(item.name == name && item.method == method && !item.isDirectory)
        val measured = MeasuredStream(zip, size)
        val result = consume(measured)
        verify(measured.read() == -1 && measured.bytes == size && measured.crc.value == crc &&
            item.size == size && item.compressedSize == packed, ArchiveIssue.HASH)
        total += measured.bytes
        return result
    }

    private class MeasuredStream(stream: InputStream, private val limit: Long) : FilterInputStream(stream) {
        var bytes = 0L
        val crc = CRC32()
        override fun read(): Int {
            val value = super.read()
            if (value != -1) {
                verify(++bytes <= limit, ArchiveIssue.LIMIT)
                crc.update(value)
            }
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = super.read(buffer, offset, length)
            if (n > 0) {
                bytes += n
                verify(bytes <= limit, ArchiveIssue.LIMIT)
                crc.update(buffer, offset, n)
            }
            return n
        }
    }
}
