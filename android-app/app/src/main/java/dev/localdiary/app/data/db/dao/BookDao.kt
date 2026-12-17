package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.BookEntity

@Dao
interface BookDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(book: BookEntity)

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT * FROM book ORDER BY created_ms, id")
    suspend fun getAll(): List<BookEntity>

    @Query(
        """SELECT b.id, b.title, b.cover, b.created_ms AS createdMs,
         (SELECT COUNT(*) FROM document c WHERE c.book_id=b.id AND c.kind='CHAPTER') AS chapterCount,
         (SELECT COUNT(DISTINCT i.sha256) FROM document c JOIN document_image i ON i.document_id=c.id
          WHERE c.book_id=b.id AND c.kind='CHAPTER') AS imageCount
        FROM book b ORDER BY b.created_ms DESC, b.id DESC""",
    )
    suspend fun summaries(): List<BookSummaryRow>

    @Query(
        """SELECT b.id, b.title, b.cover, b.created_ms AS createdMs,
         (SELECT COUNT(*) FROM document c WHERE c.book_id=b.id AND c.kind='CHAPTER') AS chapterCount,
         (SELECT COUNT(DISTINCT i.sha256) FROM document c JOIN document_image i ON i.document_id=c.id
          WHERE c.book_id=b.id AND c.kind='CHAPTER') AS imageCount
        FROM book b WHERE b.id=:id""",
    )
    suspend fun summary(id: String): BookSummaryRow?

    @Query("UPDATE book SET title=:title WHERE id=:id")
    suspend fun rename(id: String, title: String): Int

    @Query("DELETE FROM book WHERE id=:id")
    suspend fun delete(id: String): Int
}
