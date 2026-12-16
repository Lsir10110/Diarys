package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.DocumentTagEntity

@Dao
interface DocumentTagDao {
    @Query("""
        SELECT DISTINCT t.tag FROM document_tag t JOIN document d ON d.id=t.document_id
        WHERE d.kind='ENTRY' AND d.deleted_ms IS NULL ORDER BY t.tag
    """)
    suspend fun activeTags(): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: DocumentTagEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(tags: List<DocumentTagEntity>)

    @Query("SELECT tag FROM document_tag WHERE document_id = :documentId ORDER BY tag")
    suspend fun tagsOf(documentId: String): List<String>

    @Query("DELETE FROM document_tag WHERE document_id = :documentId")
    suspend fun deleteTags(documentId: String): Int

    @Query(
        """
        INSERT INTO document_tag(document_id,tag)
        SELECT :chapterId,tag FROM document_tag WHERE document_id=:id
        """,
    )
    suspend fun copyTags(chapterId: String, id: String): Long
}
