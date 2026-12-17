package dev.localdiary.app.data.archive

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.data.db.*
import dev.localdiary.app.data.files.digest
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ArchiveValidatorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val root = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
    private val validator = ArchiveValidator(context)
    private fun jobs() = File(context.noBackupFilesDir, "staging").list().orEmpty()
        .filter { it.startsWith("archive-") }.toSet()
    private val previous = jobs()

    @After fun cleanup() {
        root.deleteRecursively()
        assertEquals(previous, jobs())
    }

    private fun fixture(name: String) = File(root, name).also { file ->
        instrumentation.context.assets.open("$name-v1.zip").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
    }

    private val valid by lazy { fixture("valid") }
    private val parts by lazy {
        ZipFile(valid).use { zip ->
            zip.entries().asSequence().associate { entry ->
                entry.name to zip.getInputStream(entry).use { it.readBytes() }
            }
        }
    }
    private val records get() = parts.getValue("records.ndjson").utf8()
    private val original get() = ArchiveJson.manifest(parts.getValue("manifest.json").utf8())
    private val imageName get() = parts.keys.last()

    private fun repack(
        text: String = records,
        manifest: ManifestV1 = original,
        transform: (MutableMap<String, ByteArray>) -> Unit = {},
    ): File {
        val data = parts.toMutableMap()
        val raw = text.toByteArray()
        data["records.ndjson"] = raw
        data["manifest.json"] = manifest.copy(recordsBytes = raw.size.toLong(),
            recordsSha256 = MessageDigest.getInstance("SHA-256").apply { update(raw) }.hex()).encode()
        transform(data)
        return File(root, "repacked.zip").apply {
            ZipOutputStream(outputStream()).use { zip ->
                for ((name, bytes) in data) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }
    }

    private suspend fun rejects(file: File, issue: ArchiveIssue? = null) {
        try {
            validator.check(file)
            fail("invalid archive was accepted")
        } catch (e: ArchiveRejected) {
            if (issue != null) assertEquals(issue, e.issue)
        }
        assertEquals(previous, jobs())
    }

    @Test fun fixtureRoundTripAllFieldsAndOriginalMedia() = runBlocking {
        val source = valid
        val before = source.digest()
        validator.withStaged(source) { summary, db, dir ->
            assertEquals(2, summary.active)
            assertEquals(1, summary.trashed)
            assertEquals(2, summary.drafts)
            assertEquals(original, summary.manifest)
            assertTrue(File(dir, "check.db").isFile)
            val output = ByteArrayOutputStream()
            val manifest = ArchiveRecords.writeLocked(db, output, original.exportedMs)
            assertArrayEquals(parts.getValue("manifest.json"), manifest.encode())
            assertArrayEquals(parts.getValue("records.ndjson"), output.toByteArray())
            db.eachAsset {
                assertArrayEquals(parts.getValue("assets/" + it.sha256), File(dir, it.sha256).readBytes())
            }
        }
        assertEquals(before, source.digest())
        assertEquals(original, validator.check(repack()).manifest)
    }

    @Test fun invalidFixturesAndCancelledPreviewLeaveExistingDataAndImagesAlone() = runBlocking {
        val live = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        val sentinel = File(root, "keep").apply { writeText("keep") }
        try {
            insertValidBaseline(live)
            val entry = live.documentDao().getById(BASELINE_ENTRY_ID)
            rejects(fixture("future"), ArchiveIssue.VERSION)
            rejects(fixture("hash"))
            rejects(fixture("broken-ref"), ArchiveIssue.RELATION)
            try {
                validator.withStaged(valid) { _, _, _ -> throw CancellationException() }
            } catch (_: CancellationException) {
                assertEquals(previous, jobs())
            }
            assertEquals(entry, live.documentDao().getById(BASELINE_ENTRY_ID))
            assertEquals(TEST_SHA, live.documentImageDao().imagesOf(BASELINE_ENTRY_ID).single().sha256)
            assertEquals("keep", sentinel.readText())
        } finally {
            live.close()
        }
    }

    @Test fun correctHashCannotMaskInvalidRowsAndRelationships() = runBlocking {
        for ((from, to) in listOf(
            "\"offset16\":5" to "\"offset16\":4",
            "\"offset16\":5" to "\"offset16\":500",
            "\"block\":1" to "\"block\":2",
            "\"position\":0" to "\"position\":1",
            "2026-12-15" to "2026-02-29",
            "\"minute\":600" to "\"minute\":600,\"other\":1",
            "\"ordinal\":0" to "\"ordinal\":1",
            "\"draft_of\":\"00000000-0000-4000-8000-000000000002\"" to
                "\"draft_of\":\"00000000-0000-4000-8000-000000000003\"",
            "\"source_id\":\"00000000-0000-4000-8000-000000000001\"" to
                "\"source_id\":\"00000000-0000-4000-8000-000000000005\"",
            "同一分钟的另一篇日记。" to "   ",
            "\"width\":32" to "\"width\":33",
        )) {
            assertTrue(records.contains(from))
            rejects(repack(records.replace(from, to)))
        }
        rejects(repack(manifest = original.copy(counts = original.counts + ("anchor" to 3))), ArchiveIssue.HASH)
        // A deleted source may be absent, and a draft can legitimately have a stale base revision.
        val validConflict = records.replace("\"base_revision\":1", "\"base_revision\":2")
            .replace("\"source_id\":\"00000000-0000-4000-8000-000000000001\"",
                "\"source_id\":\"00000000-0000-4000-8000-000000000099\"")
        assertEquals(2, validator.check(repack(validConflict)).drafts)
    }

    @Test fun rejectsBadMediaAndUnexpectedOrDuplicateZipEntries() = runBlocking {
        rejects(repack { it.remove(imageName) })
        rejects(repack { it["extra.txt"] = byteArrayOf() })
        rejects(repack { it["images/other"] = it.remove(imageName)!! })
        rejects(repack { it[imageName] = ByteArray(it.getValue(imageName).size) }, ArchiveIssue.HASH)
        rejects(repack { it["manifest.json"] = ByteArray(65537) }, ArchiveIssue.LIMIT)
        val duplicate = repack { it["manifest.jsox"] = it.getValue("manifest.json") }
        val raw = duplicate.readBytes().toString(Charsets.ISO_8859_1)
        duplicate.writeBytes(raw.replace("manifest.jsox", "manifest.json").toByteArray(Charsets.ISO_8859_1))
        rejects(duplicate)
        val truncated = repack()
        truncated.writeBytes(truncated.readBytes().dropLast(22).toByteArray())
        rejects(truncated)
        val changed = repack()
        val bytes = changed.readBytes()
        val central = bytes.toString(Charsets.ISO_8859_1).lastIndexOf("PK\u0001\u0002")
        bytes[central + 41] = 0xa0.toByte()
        changed.writeBytes(bytes)
        rejects(changed)
    }

    @Test fun inlinePhotoSurvivesValidatedBackupAndRestore() = runBlocking {
        val target = File(root, "inline.zip")
        validator.withStaged(valid) { _, db, dir ->
            db.openHelper.writableDatabase.execSQL("UPDATE document_image SET offset16=0, caption='海岸'")
            val manifest = ArchiveWriter(context).writeLocked(db, original.exportedMs,
                { File(dir, it) }, target::outputStream)
            assertEquals(2, manifest.version)
        }
        validator.withStaged(target) { summary, staged, _ ->
            val restored = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
            try {
                ArchiveRecords.copyToEmptyLocked(staged, restored, summary.manifest)
                val images = restored.archiveDao().images("", -1)
                assertEquals(2, images.size)
                assertTrue(images.all { it.offset16 == 0 && it.caption == "海岸" })
            } finally {
                restored.close()
            }
        }
    }

    @Test fun realWriterReopensAndDetectsChangedBytes() = runBlocking {
        val target = File(root, "roundtrip.zip")
        val writer = ArchiveWriter(context)
        validator.withStaged(valid) { summary, db, dir ->
            val manifest = writer.writeLocked(db, original.exportedMs, { File(dir, it) }, target::outputStream)
            assertEquals(original, manifest)
            assertEquals(summary, validator.check(target))
            ZipFile(target).use { zip ->
                assertEquals(parts.keys.toList(), zip.entries().asSequence().map { it.name }.toList())
                for ((name, data) in parts) {
                    assertArrayEquals(data, zip.getInputStream(zip.getEntry(name)).use { it.readBytes() })
                }
            }
            val media = File(dir, imageName.substringAfter('/'))
            media.writeBytes(ByteArray(media.length().toInt()))
            try {
                writer.writeLocked(db, original.exportedMs, { media }, { ByteArrayOutputStream() })
                fail("changed image was accepted")
            } catch (e: ArchiveRejected) {
                assertEquals(ArchiveIssue.HASH, e.issue)
            }
        }
    }

    @Test fun startupRecoverySkipsActiveJobsAndForeignFolders() = runBlocking {
        ArchiveJobs.use(context) { active ->
            val staging = active.parentFile!!
            val old = File(staging, "archive-" + UUID.randomUUID()).apply { mkdirs() }
            val foreign = File(staging, "other-" + UUID.randomUUID()).apply { mkdirs() }
            try {
                File(old, "check.db").writeText("stale")
                File(foreign, "keep").writeText("keep")
                File(active, "keep").writeText("active")
                ArchiveJobs.recover(context)
                assertFalse(old.exists())
                assertEquals("keep", File(foreign, "keep").readText())
                assertEquals("active", File(active, "keep").readText())
            } finally {
                foreign.deleteRecursively()
                old.deleteRecursively()
            }
        }
    }

    @Test fun pagedRecordsRoundTripIncludingEmptyDbAndBinaryTagOrder() = runBlocking {
        val first = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        val second = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        try {
            val empty = ArchiveRecords.writeLocked(first, ByteArrayOutputStream(), 100)
            assertEquals(0L, empty.recordsBytes)
            val entries = (1..70).map { testEntry(UUID.randomUUID().toString(), body = "晴".repeat(4500)) }
            first.documentDao().insertAll(entries)
            first.documentTagDao().insertAll(entries.flatMap {
                listOf(testTag(it.id, "🌊"), testTag(it.id, "\uE000"))
            })
            val out = ByteArrayOutputStream()
            val manifest = ArchiveRecords.writeLocked(first, out, 500)
            assertEquals(70, manifest.counts["document"])
            assertEquals(140, manifest.counts["document_tag"])
            ArchiveRecords.stage(second, out.toByteArray().inputStream(), manifest)
            val again = ByteArrayOutputStream()
            assertEquals(manifest, ArchiveRecords.writeLocked(second, again, 500))
            assertArrayEquals(out.toByteArray(), again.toByteArray())
        } finally {
            first.close()
            second.close()
        }
    }
}
