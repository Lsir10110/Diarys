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

internal class TargetNotEmptyException : java.io.IOException("target not empty")

internal object ArchiveRecords {
    /** Caller keeps WriteGate for the entire snapshot including media, or supplies an isolated DB. */
    suspend fun writeLocked(db: DiaryDb, output: OutputStream, exportedMs: Long) = withContext(Dispatchers.IO) {
        audit(db)
        val inline = db.openHelper.readableDatabase.query(
            "SELECT 1 FROM document_image WHERE offset16 IS NOT NULL OR caption <> '' LIMIT 1",
        ).use { it.moveToFirst() }
        val stream = RecordStream(exportedMs, if (inline) 2 else 1)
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
                RecordStream(manifest.exportedMs, manifest.version).read(input, manifest) { it.insert(temp) }
                audit(temp)
            }
        } catch (_: SQLiteConstraintException) {
            throw ArchiveRejected(ArchiveIssue.RELATION)
        }
    }

    suspend fun counts(db: DiaryDb): Map<String, Int> {
        val dao = db.archiveDao()
        return mapOf(
            Table.BOOK.wireName to dao.bookCount(),
            Table.ASSET.wireName to dao.assetCount(),
            Table.DOCUMENT.wireName to dao.documentCount(),
            Table.TAG.wireName to dao.tagCount(),
            Table.IMAGE.wireName to dao.imageCount(),
            Table.ANCHOR.wireName to dao.anchorCount(),
        )
    }

    suspend fun isEmpty(db: DiaryDb): Boolean = counts(db).values.all { it == 0 }

    /** Restore a validated staging database into an empty target in one transaction. */
    suspend fun copyToEmptyLocked(
        source: DiaryDb,
        target: DiaryDb,
        expected: ManifestV1,
        afterTable: suspend (Table) -> Unit = {},
    ) {
        try {
            target.withTransaction {
                if (!isEmpty(target)) throw TargetNotEmptyException()
                val s = source.archiveDao()
                pages<BookEntity>({ s.books(it?.id.orEmpty()) }) { target.bookDao().insert(it) }
                afterTable(Table.BOOK)
                pages<AssetEntity>({ s.assets(it?.sha256.orEmpty()) }) { target.assetDao().insert(it) }
                afterTable(Table.ASSET)
                for (kind in documentKinds) {
                    pages<DocumentEntity>({ s.documents(kind, it?.id.orEmpty()) }) { target.documentDao().insert(it) }
                }
                afterTable(Table.DOCUMENT)
                pages<DocumentTagEntity>({ s.tags(it?.documentId.orEmpty(), it?.tag.orEmpty()) }) { target.documentTagDao().insert(it) }
                afterTable(Table.TAG)
                pages<DocumentImageEntity>({ s.images(it?.documentId.orEmpty(), it?.position ?: -1) }) { target.documentImageDao().insert(it) }
                afterTable(Table.IMAGE)
                pages<AnchorEntity>({ s.anchors(it?.bookId.orEmpty(), it?.kind.orEmpty()) }) { target.anchorDao().insert(it) }
                afterTable(Table.ANCHOR)
                audit(target)
                verify(counts(target) == expected.counts, ArchiveIssue.RELATION)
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
        db.openHelper.readableDatabase.query(
            """SELECT d.body,i.offset16,i.caption,i.position FROM document_image i
               JOIN document d ON d.id=i.document_id ORDER BY i.document_id,i.position""",
        ).use {
            var previous = 0
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val body = it.getString(0)
                val placement = dev.localdiary.app.domain.model.ImagePlacement(
                    if (it.isNull(1)) null else it.getInt(1), it.getString(2),
                )
                verify(placement.valid(body) && (it.getInt(3) == 0 || placement.offset(body) >= previous),
                    ArchiveIssue.RELATION)
                previous = placement.offset(body)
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
