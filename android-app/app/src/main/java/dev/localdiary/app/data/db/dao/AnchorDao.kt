package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.AnchorEntity

@Dao
interface AnchorDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(anchor: AnchorEntity)

    @Query("SELECT * FROM anchor WHERE book_id = :bookId AND kind = :kind")
    suspend fun get(bookId: String, kind: String): AnchorEntity?

    @Query(
        "UPDATE anchor SET ordinal = :ordinal, block = :block, offset16 = :offset16, updated_ms = :now " +
            "WHERE book_id = :bookId AND kind = :kind",
    )
    suspend fun update(
        bookId: String,
        kind: String,
        ordinal: Int,
        block: Int,
        offset16: Int,
        now: Long,
    ): Int

    @Query("DELETE FROM anchor WHERE book_id = :bookId AND kind = :kind")
    suspend fun delete(bookId: String, kind: String): Int
}
