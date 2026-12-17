package dev.localdiary.app.data.backup

import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.model.OpenDraftResult
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TxtManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "txt-test-${UUID.randomUUID()}").apply { mkdirs() }
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-17T01:30:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(db, clock, WriteGate(), null, { UUID.randomUUID().toString() })
    }

    @After fun cleanup() {
        db.close()
        root.deleteRecursively()
    }

    private class FakeDocuments : DocumentAccess {
        val files = mutableMapOf<Uri, File>()
        val names = mutableMapOf<Uri, String>()
        val deleted = mutableSetOf<Uri>()
        var failOutput = false

        fun put(name: String, file: File, display: String? = null): Uri {
            val uri = Uri.parse("content://test/" + UUID.randomUUID())
            files[uri] = file
            if (display != null) names[uri] = display
            return uri
        }

        override fun openOutput(uri: Uri): OutputStream {
            if (failOutput) throw IOException("write failed")
            return FileOutputStream(files[uri] ?: throw IOException("missing"))
        }

        override fun openInput(uri: Uri): InputStream =
            FileInputStream(files[uri] ?: throw IOException("missing"))

        override fun delete(uri: Uri): Boolean {
            deleted += uri
            files[uri]?.delete()
            return uri in files
        }

        override fun displayName(uri: Uri): String? = names[uri] ?: files[uri]?.name
    }

    private fun manager(documents: FakeDocuments) = TxtManager(clock, repository, documents)

    @Test fun importCreatesNewDraftWithNormalizedBodyAndValidFilenameTitle() = runBlocking {
        val documents = FakeDocuments()
        val source = File(root, "note.txt").apply {
            writeBytes(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                    "第一行\r\n第二行".toByteArray(Charsets.UTF_8),
            )
        }
        val uri = documents.put("note.txt", source, "山中笔记.txt")
        val result = manager(documents).import(uri)

        val success = result as? TxtImportResult.Success ?: error("expected import success, got $result")
        val opened = repository.openDraftById(success.draftId) as OpenDraftResult.Ready
        assertEquals("山中笔记", opened.draft.title)
        assertEquals("第一行\n第二行", opened.draft.body)
        assertEquals(null, opened.draft.draftOf)
        assertEquals("Entry-20261217-093000.txt", manager(documents).defaultEntryName())
    }

    @Test fun importRejectsInvalidTxtAndDoesNotCreateDrafts() = runBlocking {
        val documents = FakeDocuments()
        val manager = manager(documents)
        fun file(name: String, bytes: ByteArray): Uri =
            documents.put(name, File(root, name).apply { writeBytes(bytes) }, name)

        val empty = manager.import(file("empty.txt", ByteArray(0)))
        assertEquals(TxtImportResult.Failed(TxtFailure.EMPTY), empty)

        val badEncoding = manager.import(file("bad.txt", byteArrayOf('a'.code.toByte(), 0xC3.toByte(), 0x28)))
        assertEquals(TxtImportResult.Failed(TxtFailure.INVALID_ENCODING), badEncoding)

        val tooLarge = manager.import(file("large.txt", ByteArray(TextExchange.MAX_IMPORT_BYTES + 1) { 'a'.code.toByte() }))
        assertEquals(TxtImportResult.Failed(TxtFailure.TOO_LARGE), tooLarge)

        val tooLong = manager.import(file("long.txt", "a".repeat(50_001).toByteArray()))
        assertEquals(TxtImportResult.Failed(TxtFailure.TOO_LONG), tooLong)

        assertTrue(repository.drafts().isEmpty())
    }

    @Test fun importingSameNameTwiceCreatesTwoIndependentDrafts() = runBlocking {
        val documents = FakeDocuments()
        val source = File(root, "same.txt").apply { writeText("同一份正文") }
        val uri = documents.put("same.txt", source, "同名.txt")
        val manager = manager(documents)

        val first = manager.import(uri) as TxtImportResult.Success
        val second = manager.import(uri) as TxtImportResult.Success

        assertTrue(first.draftId != second.draftId)
        assertEquals(2, repository.drafts().size)
        val firstDraft = (repository.openDraftById(first.draftId) as OpenDraftResult.Ready).draft
        val secondDraft = (repository.openDraftById(second.draftId) as OpenDraftResult.Ready).draft
        assertEquals("同名", firstDraft.title)
        assertEquals("同名", secondDraft.title)
        assertEquals("同一份正文", firstDraft.body)
        assertEquals("同一份正文", secondDraft.body)
    }

    @Test fun importWithTooLongFilenameLeavesTitleEmptyButKeepsBody() = runBlocking {
        val documents = FakeDocuments()
        val source = File(root, "long-name.txt").apply { writeText("正文") }
        val uri = documents.put("long-name.txt", source, "a".repeat(120) + ".txt")
        val result = manager(documents).import(uri)
        val success = result as? TxtImportResult.Success ?: error("expected success, got $result")
        val opened = repository.openDraftById(success.draftId) as OpenDraftResult.Ready
        assertEquals("", opened.draft.title)
        assertEquals("正文", opened.draft.body)
    }

    @Test fun exportWritesUtf8BodyAndReportsEmptyOrFailedTarget() = runBlocking {
        val documents = FakeDocuments()
        val manager = manager(documents)
        val target = File(root, "out.txt")
        val uri = documents.put("out.txt", target)

        assertEquals(TxtExportResult.Success, manager.export(uri, "a\r\nb"))
        assertTrue(target.readBytes().contentEquals("a\nb".toByteArray(Charsets.UTF_8)))

        val emptyTarget = File(root, "empty.txt")
        val emptyUri = documents.put("empty.txt", emptyTarget)
        assertEquals(TxtExportResult.Empty, manager.export(emptyUri, ""))
        assertFalse(emptyTarget.exists())

        val failTarget = File(root, "fail.txt")
        val failUri = documents.put("fail.txt", failTarget)
        documents.failOutput = true
        val failed = manager.export(failUri, "正文")
        assertEquals(TxtExportResult.Failed(partialDeleteFailed = false), failed)
        assertFalse(failTarget.exists())
        assertTrue(failUri in documents.deleted)
    }
}
