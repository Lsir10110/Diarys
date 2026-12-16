package dev.localdiary.app.data.files

import android.graphics.Bitmap
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.db.testImage
import dev.localdiary.app.domain.model.ImageSource
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Uses a separate disk database. The optional A11 pause lets adb interrupt a real process. */
class ImageRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val root = File(context.noBackupFilesDir, "image-recovery-test")
    private val dbName = "image-recovery-test.db"
    private val gate = WriteGate()
    private fun open() = Room.databaseBuilder(context, DiaryDb::class.java, dbName).build()
    private class InterruptedWrite : Exception()

    @Test fun reopenAtEachBoundary() = runBlocking {
        val pause = args.getString("pauseImageAt")
        val verify = args.getString("verifyImageAt")
        val points = listOf("moved", "inserting", "removing", "unlinked", "purging", "purged")
        for (point in points) {
            if ((pause ?: verify ?: point) != point) continue
            if (verify == null) {
                context.deleteDatabase(dbName)
                root.deleteRecursively()
                val store = AssetStore(root, root)
                val db = open()
                try {
                    val pixels = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
                    val bytes = ByteArrayOutputStream()
                    pixels.compress(Bitmap.CompressFormat.PNG, 100, bytes)
                    pixels.recycle()
                    db.documentDao().insert(testEntry("existing"))
                    store.stage(ImageSource { bytes.toByteArray().inputStream() }) { image ->
                        gate.withLock {
                            store.promote(image)
                            suspend fun interrupt() {
                                if (pause == point) {
                                    File(root, "ready").writeText(point)
                                    delay(60_000)
                                    error("Expected external test interruption")
                                }
                                throw InterruptedWrite()
                            }
                            if (point == "moved") interrupt()
                            db.withTransaction {
                                db.assetDao().insert(image.asset)
                                if (point == "inserting") interrupt()
                                db.documentImageDao().insert(testImage("existing", 0, image.asset.sha256))
                            }
                            if (point == "purging" || point == "purged") {
                                check(db.documentDao().trash("existing", 1, 2000) == 1)
                                db.withTransaction {
                                    check(db.documentDao().purge("existing", 2) == 1)
                                    if (point == "purging") interrupt()
                                }
                                interrupt()
                            }
                            db.withTransaction {
                                db.documentImageDao().deleteImages("existing")
                                if (point == "removing") interrupt()
                            }
                            interrupt()
                        }
                    }
                } catch (_: InterruptedWrite) {
                    // Normal suite exercises rollback, close and reopen without terminating the runner.
                } finally {
                    db.close()
                }
            }
            val reopened = open()
            try {
                if (verify != null) assertEquals(point, File(root, "ready").readText())
                val store = AssetStore(root, root)
                store.recover(reopened, gate)
                val entry = reopened.documentDao().getById("existing")
                if (point == "purged") assertNull(entry) else assertEquals("body-existing", entry!!.body)
                if (point == "purging") assertEquals(2000L, entry!!.deletedMs)
                val links = reopened.documentImageDao().imagesOf("existing")
                val files = File(root, "assets").walk().filter { it.isFile }.toList()
                assertTrue(reopened.assetDao().orphanAssets().isEmpty())
                assertTrue(File(root, "staging").listFiles().orEmpty().isEmpty())
                if (point == "removing" || point == "purging") {
                    assertEquals(links.single().sha256, files.single().digest())
                    assertNotNull(store.load(links.single().sha256, 64, false))
                } else {
                    assertTrue(links.isEmpty())
                    assertTrue(files.isEmpty())
                }
            } finally {
                reopened.close()
                context.deleteDatabase(dbName)
                root.deleteRecursively()
            }
        }
    }
}
