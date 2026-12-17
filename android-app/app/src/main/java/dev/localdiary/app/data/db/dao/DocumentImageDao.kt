package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.DocumentImageEntity

@Dao
interface DocumentImageDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(image: DocumentImageEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(images: List<DocumentImageEntity>)

    @Query("SELECT * FROM document_image WHERE document_id = :documentId ORDER BY position")
    suspend fun imagesOf(documentId: String): List<DocumentImageEntity>

    @Query("DELETE FROM document_image WHERE document_id = :documentId")
    suspend fun deleteImages(documentId: String): Int

    @Query(
        """
        INSERT INTO document_image(document_id,position,sha256,offset16,caption)
        SELECT :chapterId,position,sha256,offset16,caption FROM document_image WHERE document_id=:id
        """,
    )
    suspend fun copyImages(chapterId: String, id: String): Long
}
