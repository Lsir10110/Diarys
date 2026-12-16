package dev.localdiary.app.data.archive

import android.content.Context
import androidx.room.Room
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.data.files.bounds
import dev.localdiary.app.data.files.decode
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ArchiveSummary(
    val manifest: ManifestV1,
    val active: Int,
    val trashed: Int,
    val drafts: Int,
)

/** Input must be a private, immutable job copy. Never opens the user's database or asset store. */
internal class ArchiveValidator(private val context: Context) {
    suspend fun check(source: File): ArchiveSummary = withStaged(source) { summary, _, _ -> summary }

    /** The temporary DB and images are only valid for the duration of the callback. */
    suspend fun <T> withStaged(
        source: File,
        consume: suspend (ArchiveSummary, DiaryDb, File) -> T,
    ): T = ArchiveJobs.use(context) { root ->
        val db = Room.databaseBuilder(context, DiaryDb::class.java, File(root, "check.db").absolutePath)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE).build()
        try {
            val manifest = validate(source, root, db)
            val dao = db.archiveDao()
            val summary = ArchiveSummary(manifest, dao.activeCount(), dao.trashCount(), dao.draftCount())
            currentCoroutineContext().ensureActive()
            consume(summary, db, root)
        } finally {
            db.close()
        }
    }

    private suspend fun validate(source: File, root: File, db: DiaryDb): ManifestV1 = try {
        ArchiveZip.read(source) { zip ->
            val manifest = zip.entry("manifest.json", ArchiveLimits.MANIFEST.toLong()) {
                ArchiveJson.manifest(it.readBytes().utf8())
            }
            verify(zip.count == 2 + manifest.counts.getValue("asset"))
            zip.entry("records.ndjson", ArchiveLimits.RECORDS) {
                ArchiveRecords.stage(db, it, manifest)
            }
            db.eachAsset { asset ->
                zip.entry("assets/" + asset.sha256, asset.bytes) { stream ->
                    checkImage(asset, stream, root)
                }
            }
            manifest
        }
    } catch (_: ZipException) {
        throw ArchiveRejected(ArchiveIssue.INVALID)
    } catch (_: EOFException) {
        throw ArchiveRejected(ArchiveIssue.INVALID)
    }

    private suspend fun checkImage(asset: AssetEntity, source: InputStream, root: File) {
        val file = File(root, "image")
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        file.outputStream().use { output ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = source.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                output.write(buffer, 0, n)
            }
        }
        val hash = digest.hex()
        verify(hash == asset.sha256 && file.length() == asset.bytes, ArchiveIssue.HASH)
        try {
            val info = file.bounds()
            verify(info.outMimeType == asset.mime && info.outWidth == asset.width && info.outHeight == asset.height,
                ArchiveIssue.IMAGE)
            val bitmap = decode(file)
            try {
                verify(bitmap.width == asset.width && bitmap.height == asset.height, ArchiveIssue.IMAGE)
            } finally {
                bitmap.recycle()
            }
        } catch (_: IOException) {
            throw ArchiveRejected(ArchiveIssue.IMAGE)
        } catch (_: IllegalArgumentException) {
            throw ArchiveRejected(ArchiveIssue.IMAGE)
        } catch (_: OutOfMemoryError) {
            throw ArchiveRejected(ArchiveIssue.LIMIT)
        }
        if (!file.renameTo(File(root, hash))) throw IOException()
    }
}
