package dev.localdiary.app.data.files

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testAnchor
import dev.localdiary.app.data.db.testBook
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.model.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ImageLifecycleTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
    private val gate = WriteGate()
    private val db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
    private val store = AssetStore(root, root)
    private val repo = RoomDiaryRepository(db, SystemClockProvider(), gate, store)
    private val blank = DraftSnapshot("", "", LocalDate.of(2026, 12, 16), 500, "UTC")
    private val id = UUID.randomUUID().toString()

    @After fun close() {
        db.close()
        root.deleteRecursively()
    }

    private fun picture(color: Int, width: Int = 120, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
        val bitmap = Bitmap.createBitmap(width, 80, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val bytes = ByteArrayOutputStream()
        check(bitmap.compress(format, 95, bytes))
        bitmap.recycle()
        return bytes.toByteArray()
    }

    private suspend fun attach(bytes: ByteArray, revision: Long = 0, draft: DraftSnapshot = blank) =
        repo.attachImage(id, revision, draft) { bytes.inputStream() }

    @Test fun nineImagesPersistInOrderAfterSourceRemovalAndDraftRecovery() = runBlocking {
        val source = File(root, "external")
        val hashes = mutableListOf<String>()
        repeat(9) { i ->
            source.writeBytes(picture(Color.rgb(20 * i, 80, 110)))
            val result = repo.attachImage(id, i.toLong(), blank.copy(images = hashes.toList())) {
                source.inputStream()
            } as ImageAttachResult.Added
            assertTrue(source.delete())
            hashes += result.hash
            assertEquals(result.hash, store.original(result.hash).digest())
            assertEquals("image/jpeg", db.assetDao().getById(result.hash)!!.mime)
            if (i == 0) {
                assertEquals(ImageAttachResult.Rejected(ImageIssue.DUPLICATE),
                    attach(picture(Color.rgb(0, 80, 110)), 1, blank.copy(images = hashes)))
            }
        }
        assertEquals(ImageAttachResult.Rejected(ImageIssue.LIMIT),
            repo.attachImage(id, 9, blank.copy(images = hashes)) { error("no read past cap") })
        assertTrue(repo.flushDraft(id, 9, blank.copy(images = hashes + hashes[0])) is DraftSaveResult.Invalid)
        assertTrue(repo.flushDraft(id, 9, blank.copy(images = hashes.take(2) + hashes[0])) is DraftSaveResult.Invalid)
        assertEquals(hashes.first(), repo.drafts().single().thumb)
        assertEquals(hashes, (repo.openDraftById(id) as OpenDraftResult.Ready).draft.images)
        val reordered = hashes.reversed()
        assertTrue(repo.flushDraft(id, 9, blank.copy(images = reordered)) is DraftSaveResult.Success)
        assertTrue(repo.commitDraft(id, 10) is DraftCommitResult.Success)
        assertEquals(reordered, repo.getEntry(id)!!.images)
        assertEquals(reordered.first(), repo.timeline(null).single().thumb)
        val reopened = AssetStore(root, root)
        assertEquals(48, reopened.load(reordered.first(), 48, true)!!.width)
        assertEquals(120, reopened.load(reordered.first(), 2560, false)!!.width)
    }

    @Test fun exifEightOrientationsReflectCornersAndRemoveMetadata() = runBlocking {
        val file = File(root, "camera.jpg")
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val expectedCorners = listOf("0123", "1032", "3210", "2301", "0213", "2031", "3120", "1302")
        for (orientation in 1..8) {
            val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
            for (y in 0 until 80) for (x in 0 until 120) bitmap.setPixel(x, y, colors[x / 60 + y / 40 * 2])
            val jpeg = ByteArrayOutputStream().also {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)
            }.toByteArray()
            bitmap.recycle()
            // Fixed little-endian TIFF with orientation and artist, independent of the platform writer.
            val exif = java.nio.ByteBuffer.allocate(54).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .put("Exif\u0000\u0000II".toByteArray()).putShort(42).putInt(8)
                .putShort(2)
                .putShort(0x112).putShort(3).putInt(1).putInt(orientation)
                .putShort(0x13b).putShort(2).putInt(10).putInt(38)
                .putInt(0).put("Synthetic\u0000".toByteArray()).array()
            file.writeBytes(jpeg.copyOf(2) + byteArrayOf(-1, -31, 0, 56) + exif + jpeg.copyOfRange(2, jpeg.size))
            assertEquals(orientation, ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
            assertEquals("Synthetic", ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_ARTIST))
            store.stage(ImageSource { file.inputStream() }) { image ->
                store.promote(image)
                val copy = store.original(image.asset.sha256)
                assertNull(ExifInterface(copy.absolutePath).getAttribute(ExifInterface.TAG_ARTIST))
                val decoded = store.load(image.asset.sha256, 2560, false)!!
                assertEquals(if (orientation < 5) 120 else 80, decoded.width)
                val corners = expectedCorners[orientation - 1]
                repeat(4) { corner ->
                    val pixel = decoded.getPixel(if (corner % 2 == 0) 10 else decoded.width - 10,
                        if (corner < 2) 10 else decoded.height - 10)
                    val expected = colors[corners[corner].digitToInt()]
                    for (shift in listOf(16, 8, 0)) {
                        assertEquals("EXIF $orientation corner $corner", ((expected shr shift) and 255).toDouble(),
                            ((pixel shr shift) and 255).toDouble(), 20.0)
                    }
                }
                decoded.recycle()
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test fun staticWebpAndTransparentPngAreResampled() = runBlocking {
        val result = attach(picture(Color.TRANSPARENT, 4000)) as ImageAttachResult.Added
        val asset = db.assetDao().getById(result.hash)!!
        assertEquals("image/png", asset.mime)
        assertTrue(asset.width in 1..2560)
        assertEquals(0, Color.alpha(store.load(result.hash, 128, false)!!.getPixel(0, 0)))
        val webp = picture(Color.RED, format = Bitmap.CompressFormat.WEBP)
        val second = attach(webp, 1, blank.copy(images = listOf(result.hash))) as ImageAttachResult.Added
        assertEquals("image/jpeg", db.assetDao().getById(second.hash)!!.mime)
    }

    @Test fun rejectsUnsupportedPartialAnimationAndOversizeWithoutDraft() = runBlocking {
        val png = picture(Color.GREEN)
        val jpeg = picture(Color.GREEN, format = Bitmap.CompressFormat.JPEG)
        val animated = png.copyOfRange(0, 33) + byteArrayOf(0, 0, 0, 8) + "acTL".toByteArray() +
            ByteArray(12) + png.copyOfRange(33, png.size)
        for (bad in listOf("GIF89a".toByteArray(), png.copyOf(png.size - 9), animated, jpeg.copyOf(jpeg.size / 2))) {
            assertTrue(attach(bad) is ImageAttachResult.Rejected)
        }
        val tooBig = repo.attachImage(id, 0, blank) {
            object : InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int) = len
            }
        }
        assertEquals(ImageAttachResult.Rejected(ImageIssue.TOO_LARGE), tooBig)
        assertTrue(repo.drafts().isEmpty())
        assertTrue(File(root, "staging").listFiles()!!.isEmpty())
    }

    @Test fun failedTransactionAndInterruptedCleanupPreserveEveryLiveReference() = runBlocking {
        val bytes = picture(Color.RED)
        val added = attach(bytes) as ImageAttachResult.Added
        val hash = added.hash
        val copy = store.original(hash)
        assertTrue(repo.commitDraft(id, 1) is DraftCommitResult.Success)
        val other = UUID.randomUUID().toString()
        assertEquals(hash, (repo.attachImage(other, 0, blank) { bytes.inputStream() } as ImageAttachResult.Added).hash)
        db.bookDao().insert(testBook("book"))
        val revision = repo.getEntry(id)!!.revision
        db.documentDao().chapter("chapter", "book", 0, id, revision, 1000)
        db.documentImageDao().copyImages("chapter", id)
        assertEquals(1, db.documentDao().trash(id, revision, 2000))
        // File promoted before a stale save. No row should be committed for the new file.
        val failed = repo.attachImage(other, 0, blank) { picture(Color.BLUE).inputStream() }
        assertTrue(failed is ImageAttachResult.SaveFailed)
        val staleJob = File(root, "staging/image-" + UUID.randomUUID()).apply { mkdirs() }
        File(staleJob, "source").writeBytes(bytes)
        val foreign = File(root, "assets/keep").apply { writeText("keep") }
        store.recover(db, gate)
        assertTrue(foreign.exists())
        assertFalse(staleJob.exists())
        assertEquals(listOf(hash), File(root, "assets").walk().filter { it.isFile && it != foreign }.map { it.name }.toList())
        assertTrue(repo.discardDraft(other, 1) is DraftDiscardResult.Success)
        assertTrue(copy.isFile)
        assertEquals(1, db.documentDao().purge(id, revision + 1))
        store.recover(db, gate)
        assertTrue(copy.isFile)
        assertNotNull(store.load(hash, 48, true))
        db.documentImageDao().deleteImages("chapter")
        store.recover(db, gate)
        assertFalse(copy.exists())
        assertNull(db.assetDao().getById(hash))
        assertFalse(File(root, "thumb/$hash").exists())
    }

    @Test fun purgePreservesBookCopiesUntilLastReferenceIsGone() = runBlocking {
        val hash = (attach(picture(Color.GREEN)) as ImageAttachResult.Added).hash
        assertTrue(repo.commitDraft(id, 1) is DraftCommitResult.Success)
        val rev = repo.getEntry(id)!!.revision
        for (book in listOf("first", "second")) {
            db.bookDao().insert(testBook(book))
            db.documentDao().chapter("chapter-$book", book, 0, id, rev, 1000)
            db.documentImageDao().copyImages("chapter-$book", id)
            db.anchorDao().insert(testAnchor(book))
        }
        assertEquals(TrashResult.SUCCESS, repo.trash(id, rev))
        store.recover(db, gate)
        assertEquals(hash, repo.trashedEntry(id)!!.images.single())
        assertEquals(TrashResult.SUCCESS, repo.restore(id, rev + 1))
        assertEquals(TrashResult.SUCCESS, repo.trash(id, rev + 2))
        val plan = repo.planPurge(id)
        assertEquals(2, plan.books.size)
        assertEquals(TrashResult.SUCCESS, repo.purge(plan))
        assertNull(db.documentDao().getById(id))
        for (book in listOf("first", "second")) {
            assertNotNull(db.anchorDao().get(book, "PROGRESS"))
            assertEquals(hash, db.documentImageDao().imagesOf("chapter-$book").single().sha256)
            assertEquals(hash, store.original(hash).digest())
            assertNotNull(store.load(hash, 48, true))
            db.openHelper.writableDatabase.execSQL("DELETE FROM book WHERE id=?", arrayOf(book))
            store.recover(db, gate)
        }
        assertFalse(store.original(hash).exists())
        assertFalse(File(root, "thumb/$hash").exists())
        assertNull(db.assetDao().getById(hash))
    }

    @Test fun committedPurgeSurvivesFailedCleanupAndStartupRetriesIt() = runBlocking {
        val hash = (attach(picture(Color.BLUE)) as ImageAttachResult.Added).hash
        assertTrue(repo.commitDraft(id, 1) is DraftCommitResult.Success)
        assertEquals(TrashResult.SUCCESS, repo.trash(id, repo.getEntry(id)!!.revision))
        val sql = db.openHelper.writableDatabase
        sql.execSQL("""CREATE TRIGGER fail_gc BEFORE DELETE ON asset
            BEGIN SELECT RAISE(ABORT, 'test rollback'); END""")
        assertEquals(TrashResult.SUCCESS, repo.purge(repo.planPurge(id)))
        assertNull(repo.trashedEntry(id))
        assertTrue(store.original(hash).isFile)
        sql.execSQL("DROP TRIGGER fail_gc")
        store.recover(db, gate)
        assertFalse(store.original(hash).exists())
        assertNull(db.assetDao().getById(hash))
    }

    @Test fun clearReclaimsMultipleBatchesExceptSharedDraftImage() = runBlocking {
        val hashes = (0..51).map { i ->
            val entry = UUID.randomUUID().toString()
            val bytes = picture(Color.rgb(i % 8 * 30, i / 8 * 30, 0))
            val result = repo.attachImage(entry, 0, blank) { bytes.inputStream() } as ImageAttachResult.Added
            assertTrue(repo.commitDraft(entry, 1) is DraftCommitResult.Success)
            assertEquals(TrashResult.SUCCESS, repo.trash(entry, repo.getEntry(entry)!!.revision))
            result.hash
        }
        assertEquals(52, hashes.distinct().size)
        assertEquals(hashes.first(), (attach(picture(Color.BLACK)) as ImageAttachResult.Added).hash)
        assertNotNull(store.load(hashes.last(), 48, true))
        assertEquals(TrashResult.SUCCESS, repo.purge(repo.planPurge(null)))
        assertEquals(listOf(hashes.first()), hashes.filter { store.original(it).isFile })
        assertTrue(db.assetDao().orphanAssets().isEmpty())
        assertFalse(File(root, "thumb/${hashes.last()}").exists())
        assertEquals(DraftDiscardResult.Success, repo.discardDraft(id, 1))
        assertFalse(store.original(hashes.first()).exists())
    }

    @Test fun neverOverwritesConflictingBytesAtDigestPath() = runBlocking {
        val bytes = picture(Color.BLACK)
        val added = attach(bytes) as ImageAttachResult.Added
        val file = store.original(added.hash)
        val changed = file.readBytes().apply { this[lastIndex] = 0 }
        file.writeBytes(changed)
        val fresh = UUID.randomUUID().toString()
        val result = repo.attachImage(fresh, 0, blank) { bytes.inputStream() }
        assertEquals(ImageAttachResult.Rejected(ImageIssue.WRITE_FAILED), result)
        assertArrayEquals(changed, file.readBytes())
        assertEquals(DraftCommitResult.Invalid(EntryValidationError.MissingImage), repo.commitDraft(id, 1))
        assertEquals(listOf(id), repo.drafts().map { it.id })
    }

    @Test fun editingExistingPhotoOnlyEntryCanReorderThenRemoveWithoutDamagingOriginal() = runBlocking {
        val first = attach(picture(Color.RED)) as ImageAttachResult.Added
        val second = attach(picture(Color.BLUE), 1, blank.copy(images = listOf(first.hash))) as ImageAttachResult.Added
        assertTrue(repo.commitDraft(id, 2) is DraftCommitResult.Success)
        val draft = (repo.openDraft(id, blank.diaryDate) as OpenDraftResult.Ready).draft
        val reversed = draft.images.reversed()
        val change = blank.copy(images = reversed, draftOf = id, baseRevision = draft.baseRevision)
        assertTrue(repo.flushDraft(draft.id, 0, change) is DraftSaveResult.Success)
        assertEquals(listOf(first.hash, second.hash), repo.getEntry(id)!!.images)
        assertEquals(reversed, (repo.openDraftById(draft.id) as OpenDraftResult.Ready).draft.images)
        assertTrue(repo.flushDraft(draft.id, 1, change.copy(images = reversed.take(1))) is DraftSaveResult.Success)
        assertTrue(store.original(first.hash).isFile)
        assertTrue(repo.commitDraft(draft.id, 2) is DraftCommitResult.Success)
        assertFalse(store.original(first.hash).exists())
        assertEquals(second.hash, repo.getEntry(id)!!.images.single())
    }

    @Test fun missingFileBlocksBothCommitsAndCacheCannotMaskLoss() = runBlocking {
        val added = attach(picture(Color.RED)) as ImageAttachResult.Added
        assertNotNull(store.load(added.hash, 64, true))
        assertTrue(store.original(added.hash).delete())
        assertNull(store.load(added.hash, 64, true))
        assertEquals(DraftCommitResult.Invalid(EntryValidationError.MissingImage), repo.commitDraft(id, 1))
        assertEquals(DraftCommitResult.Invalid(EntryValidationError.MissingImage), repo.saveDraftAsNew(id, 1))
        assertTrue(repo.flushDraft(id, 1, blank.copy(body = "仍能编辑")) is DraftSaveResult.Success)
        assertTrue(repo.commitDraft(id, 2) is DraftCommitResult.Success)
        assertEquals("仍能编辑", repo.getEntry(id)!!.body)
    }
}
