package dev.localdiary.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.AssetEntity

@Dao
interface AssetDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(asset: AssetEntity)

    @Query("SELECT * FROM asset WHERE sha256 = :sha256")
    suspend fun getById(sha256: String): AssetEntity?

    @Query("SELECT DISTINCT sha256 FROM document_image WHERE sha256 IN (:hashes)")
    suspend fun referenced(hashes: List<String>): List<String>

    @Query(
        """
        DELETE FROM asset WHERE sha256 IN (:hashes)
        AND NOT EXISTS (SELECT 1 FROM document_image i WHERE i.sha256=asset.sha256)
        """,
    )
    suspend fun deleteUnused(hashes: List<String>): Int

    @Query(
        """
        SELECT sha256 FROM asset a WHERE NOT EXISTS
         (SELECT 1 FROM document_image i WHERE i.sha256=a.sha256)
        """,
    )
    suspend fun orphanAssets(): List<String>
}
