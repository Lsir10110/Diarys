package dev.localdiary.app.data.archive

import android.content.Context
import dev.localdiary.app.data.db.DiaryDb
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** V1 payload only. The caller holds WriteGate, owns destination selection and verifies by reopening. */
internal class ArchiveWriter(private val context: Context) {
    suspend fun writeLocked(
        db: DiaryDb,
        exportedMs: Long,
        original: (String) -> File,
        openNewOutput: () -> OutputStream,
        onPreflight: suspend (ArchiveExportBudget) -> Unit = {},
        onProgress: suspend (ArchiveWriteProgress) -> Unit = {},
    ): ManifestV1 = ArchiveJobs.use(context) { dir ->
        val records = File(dir, "records.ndjson")
        val manifest = records.outputStream().buffered().use {
            ArchiveRecords.writeLocked(db, it, exportedMs)
        }
        val header = manifest.encode()
        var total = manifest.recordsBytes + header.size
        var assetBytes = 0L
        db.eachAsset {
            assetBytes += it.bytes
            total += it.bytes
            verify(total <= ArchiveLimits.TOTAL, ArchiveIssue.LIMIT)
            verify(original(it.sha256).length() == it.bytes, ArchiveIssue.IMAGE)
        }
        currentCoroutineContext().ensureActive()
        onPreflight(ArchiveExportBudget(manifest.recordsBytes, assetBytes, total))
        openNewOutput().buffered().use { sink ->
            writeZip(db, sink, header, records, manifest, original, total, onProgress)
        }
        manifest
    }

    private suspend fun writeZip(
        db: DiaryDb,
        sink: OutputStream,
        header: ByteArray,
        records: File,
        manifest: ManifestV1,
        original: (String) -> File,
        total: Long,
        onProgress: suspend (ArchiveWriteProgress) -> Unit,
    ) {
        ZipOutputStream(LimitedOutput(sink)).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(header)
            zip.closeEntry()
            var progressDone = header.size.toLong()
            onProgress(ArchiveWriteProgress(ArchiveWritePhase.RECORDS, progressDone, total))
            val buffer = ByteArray(65536)
            suspend fun copy(
                name: String,
                file: File,
                expected: Long,
                hash: String,
                phase: ArchiveWritePhase,
            ) {
                zip.putNextEntry(ZipEntry(name))
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                var lastReport = 0L
                file.inputStream().use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        size += n
                        verify(size <= expected, ArchiveIssue.HASH)
                        digest.update(buffer, 0, n)
                        zip.write(buffer, 0, n)
                        if (size - lastReport >= 256 * 1024) {
                            lastReport = size
                            onProgress(ArchiveWriteProgress(phase, progressDone + size, total))
                        }
                    }
                }
                verify(size == expected && digest.hex() == hash, ArchiveIssue.HASH)
                zip.closeEntry()
                progressDone += expected
                onProgress(ArchiveWriteProgress(phase, progressDone, total))
            }
            copy(
                "records.ndjson",
                records,
                manifest.recordsBytes,
                manifest.recordsSha256,
                ArchiveWritePhase.RECORDS,
            )
            db.eachAsset {
                copy(
                    "assets/" + it.sha256,
                    original(it.sha256),
                    it.bytes,
                    it.sha256,
                    ArchiveWritePhase.ASSETS,
                )
            }
        }
    }

    private class LimitedOutput(private val sink: OutputStream) : OutputStream() {
        private var written = 0L
        override fun write(b: Int) {
            verify(++written <= ArchiveLimits.ZIP, ArchiveIssue.LIMIT)
            sink.write(b)
        }
        override fun write(bytes: ByteArray, off: Int, len: Int) {
            written += len
            verify(written <= ArchiveLimits.ZIP, ArchiveIssue.LIMIT)
            sink.write(bytes, off, len)
        }
        override fun flush() = sink.flush()
    }
}