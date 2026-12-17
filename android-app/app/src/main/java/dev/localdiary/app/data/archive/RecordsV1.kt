package dev.localdiary.app.data.archive

import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.entity.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal enum class Table(val wireName: String) {
    BOOK("book"), ASSET("asset"), DOCUMENT("document"), TAG("document_tag"), IMAGE("document_image"), ANCHOR("anchor")
}

internal sealed interface RecordV1 {
    val table: Table
    suspend fun insert(db: DiaryDb)
    fun fields(): JsonObject
}

@Serializable
internal data class BookV1(
    val id: String,
    val title: String,
    val cover: String,
    @SerialName("created_ms") val createdMs: Long,
) : RecordV1 {
    override val table get() = Table.BOOK
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.bookDao().insert(
        BookEntity(id, title, cover, createdMs),
    )
}

internal fun BookEntity.toRecord() = BookV1(id, title, cover, createdMs)

@Serializable
internal data class AssetV1(
    val sha256: String,
    val mime: String,
    val bytes: Long,
    val width: Int,
    val height: Int,
) : RecordV1 {
    override val table get() = Table.ASSET
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.assetDao().insert(
        AssetEntity(sha256, mime, bytes, width, height),
    )
}

internal fun AssetEntity.toRecord() = AssetV1(sha256, mime, bytes, width, height)

@Serializable
internal data class DocumentV1(
    val id: String,
    val kind: String,
    @SerialName("diary_date") val diaryDate: String,
    val minute: Int,
    @SerialName("zone_id") val zoneId: String,
    val title: String,
    val body: String,
    val mood: String?,
    val place: String?,
    val favorite: Int,
    @SerialName("created_ms") val createdMs: Long,
    @SerialName("updated_ms") val updatedMs: Long,
    val revision: Long,
    @SerialName("deleted_ms") val deletedMs: Long?,
    @SerialName("draft_of") val draftOf: String?,
    @SerialName("base_revision") val baseRevision: Long?,
    @SerialName("book_id") val bookId: String?,
    val ordinal: Int?,
    @SerialName("source_id") val sourceId: String?,
) : RecordV1 {
    override val table get() = Table.DOCUMENT
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.documentDao().insert(
        DocumentEntity(
            id = id,
            kind = kind,
            diaryDate = diaryDate,
            minute = minute,
            zoneId = zoneId,
            title = title,
            body = body,
            mood = mood,
            place = place,
            favorite = favorite == 1,
            createdMs = createdMs,
            updatedMs = updatedMs,
            revision = revision,
            deletedMs = deletedMs,
            draftOf = draftOf,
            baseRevision = baseRevision,
            bookId = bookId,
            ordinal = ordinal,
            sourceId = sourceId,
        ),
    )
}

internal fun DocumentEntity.toRecord() = DocumentV1(
    id = id,
    kind = kind,
    diaryDate = diaryDate,
    minute = minute,
    zoneId = zoneId,
    title = title,
    body = body,
    mood = mood,
    place = place,
    favorite = if (favorite) 1 else 0,
    createdMs = createdMs,
    updatedMs = updatedMs,
    revision = revision,
    deletedMs = deletedMs,
    draftOf = draftOf,
    baseRevision = baseRevision,
    bookId = bookId,
    ordinal = ordinal,
    sourceId = sourceId,
)

@Serializable
internal data class DocumentTagV1(
    @SerialName("document_id") val documentId: String,
    val tag: String,
) : RecordV1 {
    override val table get() = Table.TAG
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.documentTagDao().insert(
        DocumentTagEntity(documentId, tag),
    )
}

internal fun DocumentTagEntity.toRecord() = DocumentTagV1(documentId, tag)

@Serializable
internal data class DocumentImageV1(
    @SerialName("document_id") val documentId: String,
    val position: Int,
    val sha256: String,
    val offset16: Int? = null,
    val caption: String = "",
) : RecordV1 {
    override val table get() = Table.IMAGE
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.documentImageDao().insert(
        DocumentImageEntity(documentId, position, sha256, offset16, caption),
    )
}

internal fun DocumentImageEntity.toRecord() = DocumentImageV1(documentId, position, sha256, offset16, caption)

@Serializable
internal data class AnchorV1(
    @SerialName("book_id") val bookId: String,
    val kind: String,
    val ordinal: Int,
    val block: Int,
    val offset16: Int,
    @SerialName("updated_ms") val updatedMs: Long,
) : RecordV1 {
    override val table get() = Table.ANCHOR
    override fun fields() = Json.encodeToJsonElement(this).jsonObject
    override suspend fun insert(db: DiaryDb) = db.anchorDao().insert(
        AnchorEntity(bookId, kind, ordinal, block, offset16, updatedMs),
    )
}

internal fun AnchorEntity.toRecord() = AnchorV1(bookId, kind, ordinal, block, offset16, updatedMs)
