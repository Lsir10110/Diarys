package dev.localdiary.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "document_tag",
    primaryKeys = ["document_id", "tag"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["tag", "document_id"], name = "ix_tag"),
    ],
)
data class DocumentTagEntity(
    @ColumnInfo(name = "document_id")
    val documentId: String,
    @ColumnInfo(name = "tag")
    val tag: String,
)
