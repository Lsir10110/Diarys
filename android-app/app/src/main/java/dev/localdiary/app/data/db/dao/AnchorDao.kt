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
}
