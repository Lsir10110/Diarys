package dev.localdiary.app.data.archive

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.entity.*
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun <T> pages(next: suspend (T?) -> List<T>, consume: suspend (T) -> Unit) {
    var last: T? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val page = next(last)
        if (page.isEmpty()) return
        for (row in page) consume(row)
        last = page.last()
    }
}

internal suspend fun DiaryDb.eachAsset(consume: suspend (AssetEntity) -> Unit) =
    pages({ archiveDao().assets(it?.sha256.orEmpty()) }, consume)

internal object ArchiveRecords {
    /** Caller keeps WriteGate for the entire snapshot including media, or supplies an isolated DB. */
    suspend fun writeLocked(db: DiaryDb, output: OutputStream, exportedMs: Long) = withContext(Dispatchers.IO) {
        audit(db)
        val stream = RecordStream(exportedMs)
        val dao = db.archiveDao()
        pages<BookEntity>({ dao.books(it?.id.orEmpty()) }) { stream.write(it.toRecord(), output) }
        db.eachAsset { stream.write(it.toRecord(), output) }
        for (kind in documentKinds) {
            pages<DocumentEntity>({ dao.documents(kind, it?.id.orEmpty()) }) { stream.write(it.toRecord(), output) }
        }
        pages<DocumentTagEntity>({ dao.tags(it?.documentId.orEmpty(), it?.tag.orEmpty()) }) { stream.write(it.toRecord(), output) }
        pages<DocumentImageEntity>({ dao.images(it?.documentId.orEmpty(), it?.position ?: -1) }) { stream.write(it.toRecord(), output) }
        pages<AnchorEntity>({ dao.anchors(it?.bookId.orEmpty(), it?.kind.orEmpty()) }) { stream.write(it.toRecord(), output) }
        stream.finish()
    }

    /** Only for the disposable staging database. No transaction spans a media copy. */
    suspend fun stage(temp: DiaryDb, input: InputStream, manifest: ManifestV1) {
        try {
            temp.withTransaction {
                RecordStream(manifest.exportedMs).read(input, manifest) { it.insert(temp) }
                audit(temp)
            }
        } catch (_: SQLiteConstraintException) {
            throw ArchiveRejected(ArchiveIssue.RELATION)
        }
    }

    private suspend fun audit(db: DiaryDb) {
        val dao = db.archiveDao()
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use {
            verify(!it.moveToFirst(), ArchiveIssue.RELATION)
        }
        verify(!dao.invalidRelations(), ArchiveIssue.RELATION)
        // SQLite length() counts code points. Anchors use UTF-16, including both units of an emoji.
        dao.textAnchors().use {
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val text = it.getString(0)
                val offset = it.getInt(1)
                verify(offset in 0..text.length && (offset == text.length || !text[offset].isLowSurrogate()),
                    ArchiveIssue.RELATION)
            }
        }
        dao.textEntries().use {
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                verify(it.getString(0).isNotBlank() || it.getString(1).isNotBlank(), ArchiveIssue.RELATION)
            }
        }
    }
}
