package dev.localdiary.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "asset")
data class AssetEntity(
    @PrimaryKey
    @ColumnInfo(name = "sha256")
    val sha256: String,
    @ColumnInfo(name = "mime")
    val mime: String,
    @ColumnInfo(name = "bytes")
    val bytes: Long,
    @ColumnInfo(name = "width")
    val width: Int,
    @ColumnInfo(name = "height")
    val height: Int,
)
