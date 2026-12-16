package dev.localdiary.app.data.db

import dev.localdiary.app.data.db.entity.AnchorEntity
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.data.db.entity.BookEntity
import dev.localdiary.app.data.db.entity.DocumentEntity
import dev.localdiary.app.data.db.entity.DocumentImageEntity
import dev.localdiary.app.data.db.entity.DocumentTagEntity

internal const val TEST_ZONE = "Asia/Shanghai"
internal const val TEST_SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
internal const val TEST_SHA_2 = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
internal const val BASELINE_BOOK_ID = "book-1"
internal const val BASELINE_ENTRY_ID = "entry-1"
internal const val BASELINE_DRAFT_ID = "draft-1"
internal const val BASELINE_CHAPTER_ID = "chapter-1"

internal fun testEntry(
    id: String,
    diaryDate: String = "2026-12-16",
    minute: Int = 600,
    title: String = "title-$id",
    body: String = "body-$id",
    mood: String? = "CALM",
    place: String? = null,
    favorite: Boolean = false,
    revision: Long = 1,
    deletedMs: Long? = null,
    createdMs: Long = 1_000L,
    updatedMs: Long = 1_000L,
    zoneId: String = TEST_ZONE,
): DocumentEntity = DocumentEntity(
    id = id,
    kind = "ENTRY",
    diaryDate = diaryDate,
    minute = minute,
    zoneId = zoneId,
    title = title,
    body = body,
    mood = mood,
    place = place,
    favorite = favorite,
    createdMs = createdMs,
    updatedMs = updatedMs,
    revision = revision,
    deletedMs = deletedMs,
    draftOf = null,
    baseRevision = null,
    bookId = null,
    ordinal = null,
    sourceId = null,
)

internal fun testDraft(
    id: String,
    targetId: String,
    baseRevision: Long = 1,
    diaryDate: String = "2026-12-16",
    minute: Int = 600,
    title: String = "draft-$id",
    body: String = "draft-body-$id",
    revision: Long = 1,
    createdMs: Long = 1_000L,
    updatedMs: Long = 1_000L,
): DocumentEntity = DocumentEntity(
    id = id,
    kind = "DRAFT",
    diaryDate = diaryDate,
    minute = minute,
    zoneId = TEST_ZONE,
    title = title,
    body = body,
    mood = null,
    place = null,
    favorite = false,
    createdMs = createdMs,
    updatedMs = updatedMs,
    revision = revision,
    deletedMs = null,
    draftOf = targetId,
    baseRevision = baseRevision,
    bookId = null,
    ordinal = null,
    sourceId = null,
)

internal fun testBook(
    id: String,
    title: String = "book-$id",
    cover: String = "CLOTH",
    createdMs: Long = 1_000L,
): BookEntity = BookEntity(id = id, title = title, cover = cover, createdMs = createdMs)

internal fun testAsset(
    sha256: String = TEST_SHA,
    mime: String = "image/jpeg",
    bytes: Long = 12_345L,
    width: Int = 100,
    height: Int = 200,
): AssetEntity = AssetEntity(
    sha256 = sha256,
    mime = mime,
    bytes = bytes,
    width = width,
    height = height,
)

internal fun testImage(
    documentId: String,
    position: Int,
    sha256: String = TEST_SHA,
): DocumentImageEntity = DocumentImageEntity(
    documentId = documentId,
    position = position,
    sha256 = sha256,
)

internal fun testTag(documentId: String, tag: String): DocumentTagEntity =
    DocumentTagEntity(documentId = documentId, tag = tag)

internal fun testAnchor(
    bookId: String,
    kind: String = "PROGRESS",
    ordinal: Int = 0,
    block: Int = 0,
    offset16: Int = 0,
    updatedMs: Long = 1_000L,
): AnchorEntity = AnchorEntity(
    bookId = bookId,
    kind = kind,
    ordinal = ordinal,
    block = block,
    offset16 = offset16,
    updatedMs = updatedMs,
)

/**
 * Writes one dataset that satisfies every cross-row rule in docs/sql/audit.sql.
 * It covers all six tables, an active entry, its draft, and a chapter snapshot.
 */
internal suspend fun insertValidBaseline(db: DiaryDb, now: Long = 1_000L) {
    db.bookDao().insert(testBook(id = BASELINE_BOOK_ID, title = "山路", createdMs = now))
    db.documentDao().insert(
        testEntry(
            id = BASELINE_ENTRY_ID,
            title = "第一篇",
            body = "山路上的第一篇日记",
            place = "home",
            favorite = true,
            createdMs = now,
            updatedMs = now,
        ),
    )
    db.documentDao().insert(
        testDraft(
            id = BASELINE_DRAFT_ID,
            targetId = BASELINE_ENTRY_ID,
            baseRevision = 1,
            title = "尚未提交的草稿",
            body = "草稿不应出现在时间线",
            createdMs = now,
            updatedMs = now,
        ),
    )
    db.documentTagDao().insertAll(
        listOf(
            testTag(BASELINE_ENTRY_ID, "work"),
            testTag(BASELINE_ENTRY_ID, "生活"),
        ),
    )
    db.assetDao().insert(testAsset())
    db.documentImageDao().insert(testImage(BASELINE_ENTRY_ID, position = 0))
    check(
        db.documentDao().chapter(
            chapterId = BASELINE_CHAPTER_ID,
            bookId = BASELINE_BOOK_ID,
            ordinal = 0,
            id = BASELINE_ENTRY_ID,
            rev = 1,
            now = now,
        ) > 0,
    )
    check(db.documentTagDao().copyTags(BASELINE_CHAPTER_ID, BASELINE_ENTRY_ID) > 0)
    check(db.documentImageDao().copyImages(BASELINE_CHAPTER_ID, BASELINE_ENTRY_ID) > 0)
    db.anchorDao().insert(
        testAnchor(
            bookId = BASELINE_BOOK_ID,
            kind = "PROGRESS",
            ordinal = 0,
            block = 1,
            offset16 = 0,
            updatedMs = now,
        ),
    )
}
