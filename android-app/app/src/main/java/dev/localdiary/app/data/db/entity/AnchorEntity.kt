package dev.localdiary.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "anchor",
    primaryKeys = ["book_id", "kind"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["book_id", "ordinal"],
            childColumns = ["book_id", "ordinal"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["book_id", "ordinal"], name = "ix_anchor_chapter"),
    ],
)
data class AnchorEntity(
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "ordinal")
    val ordinal: Int,
    @ColumnInfo(name = "block")
    val block: Int,
    @ColumnInfo(name = "offset16")
    val offset16: Int,
    @ColumnInfo(name = "updated_ms")
    val updatedMs: Long,
)
