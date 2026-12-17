package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import dev.localdiary.app.data.db.entity.*

/** Fixed, bounded projections for archive transfer. The archive never supplies SQL identifiers. */
@Dao
interface ArchiveDao {
    @Query("SELECT * FROM book WHERE id > :after ORDER BY id LIMIT 128")
    suspend fun books(after: String): List<BookEntity>

    @Query("SELECT * FROM asset WHERE sha256 > :after ORDER BY sha256 LIMIT 128")
    suspend fun assets(after: String): List<AssetEntity>

    @Query("SELECT * FROM document WHERE kind=:kind AND id > :after ORDER BY id LIMIT 12")
    suspend fun documents(kind: String, after: String): List<DocumentEntity>

    @Query("""SELECT * FROM document_tag WHERE document_id >= :id AND
        (document_id > :id OR tag > :tag) ORDER BY document_id,tag LIMIT 128""")
    suspend fun tags(id: String, tag: String): List<DocumentTagEntity>

    @Query("""SELECT * FROM document_image WHERE document_id >= :id AND
        (document_id > :id OR position > :position) ORDER BY document_id,position LIMIT 128""")
    suspend fun images(id: String, position: Int): List<DocumentImageEntity>

    @Query("""SELECT * FROM anchor WHERE book_id >= :id AND
        (book_id > :id OR kind > :kind) ORDER BY book_id,kind LIMIT 128""")
    suspend fun anchors(id: String, kind: String): List<AnchorEntity>

    @Query("""SELECT EXISTS(
        SELECT 1 FROM document WHERE id='' OR kind NOT IN ('ENTRY','DRAFT','CHAPTER') OR favorite NOT IN (0,1)
        UNION ALL SELECT 1 FROM document d JOIN document e ON e.id=d.draft_of
            WHERE e.kind!='ENTRY' OR e.deleted_ms IS NOT NULL
        UNION ALL SELECT 1 FROM document c JOIN document e ON e.id=c.source_id WHERE e.kind!='ENTRY'
        UNION ALL SELECT 1 FROM book b LEFT JOIN document c ON b.id=c.book_id
            GROUP BY b.id HAVING b.id='' OR count(c.id) NOT BETWEEN 1 AND 365
            OR min(c.ordinal)!=0 OR max(c.ordinal)!=count(c.id)-1
        UNION ALL SELECT 1 FROM asset a WHERE sha256='' OR NOT EXISTS
            (SELECT 1 FROM document_image i WHERE i.sha256=a.sha256)
        UNION ALL SELECT 1 FROM document_tag GROUP BY document_id HAVING count(*)>10
        UNION ALL SELECT 1 FROM document_image GROUP BY document_id
            HAVING min(position)!=0 OR max(position)!=count(*)-1 OR count(*)>9
        UNION ALL SELECT 1 FROM anchor a JOIN document c ON c.book_id=a.book_id AND c.ordinal=a.ordinal
            WHERE a.block>0 AND NOT EXISTS
            (SELECT 1 FROM document_image i WHERE i.document_id=c.id AND i.position=a.block-1)
    )""")
    suspend fun invalidRelations(): Boolean

    @Query("""SELECT c.body, a.offset16 FROM anchor a
        JOIN document c ON c.book_id=a.book_id AND c.ordinal=a.ordinal WHERE a.block=0""")
    fun textAnchors(): android.database.Cursor

    @Query("""SELECT title,body FROM document d WHERE kind!='DRAFT'
        AND NOT EXISTS (SELECT 1 FROM document_image i WHERE i.document_id=d.id)""")
    fun textEntries(): android.database.Cursor

    @Query("""SELECT count(*) FROM document WHERE kind='ENTRY' AND deleted_ms IS NOT NULL""")
    suspend fun trashCount(): Int

    @Query("SELECT count(*) FROM document WHERE kind='DRAFT'")
    suspend fun draftCount(): Int

    @Query("SELECT count(*) FROM document WHERE kind='ENTRY' AND deleted_ms IS NULL")
    suspend fun activeCount(): Int

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM asset")
    suspend fun assetBytes(): Long

    @Query("SELECT count(*) FROM asset")
    suspend fun assetCount(): Int

    @Query("SELECT count(*) FROM book")
    suspend fun bookCount(): Int

    @Query("SELECT count(*) FROM document")
    suspend fun documentCount(): Int

    @Query("SELECT count(*) FROM document_tag")
    suspend fun tagCount(): Int

    @Query("SELECT count(*) FROM document_image")
    suspend fun imageCount(): Int

    @Query("SELECT count(*) FROM anchor")
    suspend fun anchorCount(): Int
}
