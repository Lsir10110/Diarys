package dev.localdiary.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "document",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["draft_of"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["draft_of"], name = "uq_draft", unique = true),
        Index(value = ["book_id", "ordinal"], name = "uq_chapter", unique = true),
        Index(value = ["book_id", "source_id"], name = "uq_source", unique = true),
        Index(value = ["kind", "deleted_ms", "diary_date", "minute", "id"], name = "ix_timeline"),
        Index(
            value = ["kind", "deleted_ms", "favorite", "diary_date", "minute", "id"],
            name = "ix_favorites",
        ),
        Index(value = ["kind", "updated_ms"], name = "ix_drafts"),
    ],
)
data class DocumentEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "diary_date")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "zone_id")
    val zoneId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "body")
    val body: String,
    @ColumnInfo(name = "mood")
    val mood: String?,
    @ColumnInfo(name = "place")
    val place: String?,
    @ColumnInfo(name = "favorite")
    val favorite: Boolean,
    @ColumnInfo(name = "created_ms")
    val createdMs: Long,
    @ColumnInfo(name = "updated_ms")
    val updatedMs: Long,
    @ColumnInfo(name = "revision")
    val revision: Long,
    @ColumnInfo(name = "deleted_ms")
    val deletedMs: Long?,
    @ColumnInfo(name = "draft_of")
    val draftOf: String?,
    @ColumnInfo(name = "base_revision")
    val baseRevision: Long?,
    @ColumnInfo(name = "book_id")
    val bookId: String?,
    @ColumnInfo(name = "ordinal")
    val ordinal: Int?,
    @ColumnInfo(name = "source_id")
    val sourceId: String?,
)
