package dev.localdiary.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "document_image",
    primaryKeys = ["document_id", "position"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AssetEntity::class,
            parentColumns = ["sha256"],
            childColumns = ["sha256"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["sha256"], name = "ix_image_asset"),
        Index(value = ["document_id", "sha256"], name = "uq_image", unique = true),
    ],
)
data class DocumentImageEntity(
    @ColumnInfo(name = "document_id")
    val documentId: String,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "sha256")
    val sha256: String,
    val offset16: Int? = null,
    @ColumnInfo(defaultValue = "''")
    val caption: String = "",
)
