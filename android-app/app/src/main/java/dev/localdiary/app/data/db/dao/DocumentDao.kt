package dev.localdiary.app.data.db.dao

import dev.localdiary.app.domain.model.RetainedBook
import dev.localdiary.app.domain.model.TrashItem
import dev.localdiary.app.domain.model.TrashVersion
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.localdiary.app.data.db.entity.DocumentEntity

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(documents: List<DocumentEntity>)

    @Query("SELECT * FROM document WHERE id = :id")
    suspend fun getById(id: String): DocumentEntity?

    @Query(
        """
        SELECT * FROM document
        WHERE kind='DRAFT' AND deleted_ms IS NULL AND draft_of=:entryId
        LIMIT 1
        """,
    )
    suspend fun getDraftForEntry(entryId: String): DocumentEntity?

    @Query(
        """
        SELECT id,draft_of,diary_date,minute,title,substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,updated_ms,revision,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document AS d
        WHERE kind='DRAFT' AND deleted_ms IS NULL
        ORDER BY updated_ms DESC,id DESC
        """,
    )
    suspend fun drafts(): List<DraftListItem>

    @Query(
        """
        SELECT id,diary_date,minute,title,substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,mood,favorite,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document AS d
        WHERE kind='ENTRY' AND deleted_ms IS NULL
         AND (:beforeDate IS NULL OR diary_date<:beforeDate
         OR (diary_date=:beforeDate AND minute<:beforeMinute)
         OR (diary_date=:beforeDate AND minute=:beforeMinute AND id<:beforeId))
        ORDER BY diary_date DESC,minute DESC,id DESC LIMIT 30
        """,
    )
    suspend fun timeline(
        beforeDate: String?,
        beforeMinute: Int?,
        beforeId: String?,
    ): List<TimelineItem>

    @Query(
        """
        SELECT diary_date,count(*) AS total FROM document
        WHERE kind='ENTRY' AND deleted_ms IS NULL AND diary_date>=:lo AND diary_date<:hi
        GROUP BY diary_date ORDER BY diary_date
        """,
    )
    suspend fun month(lo: String, hi: String): List<MonthCount>

    @Query(
        """
        SELECT id,diary_date,minute,title,substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,mood,favorite,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document d
        WHERE kind='ENTRY' AND deleted_ms IS NULL
         AND (:day IS NULL OR diary_date=:day)
         AND (:place IS NULL OR place=:place)
         AND (:onlyFav=0 OR favorite=1)
         AND (:tag IS NULL OR EXISTS(SELECT 1 FROM document_tag WHERE document_id=d.id AND tag=:tag))
         AND (:mood IS NULL OR mood=:mood)
         AND (:q='' OR instr(lower(title),lower(:q))>0 OR instr(lower(body),lower(:q))>0
         OR instr(lower(coalesce(place,'')),lower(:q))>0
         OR EXISTS(SELECT 1 FROM document_tag WHERE document_id=d.id AND instr(lower(tag),lower(:q))>0))
        ORDER BY diary_date DESC,minute DESC,id DESC LIMIT 30 OFFSET :skip
        """,
    )
    suspend fun search(
        onlyFav: Boolean,
        tag: String?,
        mood: String?,
        q: String,
        skip: Int,
        place: String? = null,
        day: String? = null,
    ): List<TimelineItem>

    @Query("""
        SELECT diary_date,count(*) AS total FROM document
        WHERE kind='ENTRY' AND deleted_ms IS NULL AND diary_date BETWEEN '9999-12-01' AND '9999-12-31'
        GROUP BY diary_date ORDER BY diary_date
    """)
    suspend fun lastMonth(): List<MonthCount>

    @Query("""
        SELECT DISTINCT place FROM document WHERE kind='ENTRY' AND deleted_ms IS NULL
        AND place IS NOT NULL ORDER BY place
    """)
    suspend fun places(): List<String>

    @Query("""
        UPDATE document SET favorite=:value,updated_ms=:now,revision=revision+1
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
    """)
    suspend fun favorite(id: String, rev: Long, value: Boolean, now: Long): Int

    @Query("""
        UPDATE document SET base_revision=base_revision+1
        WHERE kind='DRAFT' AND draft_of=:id AND base_revision=:rev
    """)
    suspend fun advanceDraftBase(id: String, rev: Long): Int

    @Query("""
        SELECT id,revision,diary_date AS date,minute,title,deleted_ms AS deletedMs,favorite,
         substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,8194,8195,8196,8197,
            8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document d WHERE kind='ENTRY' AND deleted_ms IS NOT NULL
        ORDER BY deleted_ms DESC,id DESC LIMIT :limit
    """)
    suspend fun trashed(limit: Int): List<TrashItem>

    @Query("""
        SELECT id,revision FROM document WHERE kind='ENTRY' AND deleted_ms IS NOT NULL
        AND (:sourceId IS NULL OR id=:sourceId) ORDER BY id
    """)
    suspend fun trashVersions(sourceId: String?): List<TrashVersion>

    @Query("""
        SELECT b.id,b.title,count(*) AS copies,min(c.ordinal)+1 AS firstChapter
        FROM book b JOIN document c ON c.book_id=b.id
        JOIN document e ON c.source_id=e.id
        WHERE c.kind='CHAPTER' AND e.kind='ENTRY' AND e.deleted_ms IS NOT NULL
        AND (:sourceId IS NULL OR e.id=:sourceId)
        GROUP BY b.id,b.title,b.created_ms ORDER BY b.created_ms DESC,b.id DESC
    """)
    suspend fun retainedBooks(sourceId: String?): List<RetainedBook>

    @Query("""
        SELECT DISTINCT i.sha256 FROM document_image i JOIN document e ON e.id=i.document_id
        WHERE e.kind='ENTRY' AND e.deleted_ms IS NOT NULL AND (:sourceId IS NULL OR e.id=:sourceId)
    """)
    suspend fun trashHashes(sourceId: String?): List<String>

    @Query("DELETE FROM document WHERE kind='ENTRY' AND deleted_ms IS NOT NULL")
    suspend fun emptyTrash(): Int

    @Query(
        """
        UPDATE document SET deleted_ms=:now,updated_ms=:now,revision=revision+1
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
         AND NOT EXISTS(SELECT 1 FROM document WHERE draft_of=:id)
        """,
    )
    suspend fun trash(id: String, rev: Long, now: Long): Int

    @Query(
        """
        UPDATE document SET deleted_ms=NULL,updated_ms=:now,revision=revision+1
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NOT NULL AND revision=:rev
        """,
    )
    suspend fun restore(id: String, rev: Long, now: Long): Int

    @Query(
        """
        DELETE FROM document WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NOT NULL AND revision=:rev
        """,
    )
    suspend fun purge(id: String, rev: Long): Int

    @Query(
        """
        INSERT INTO document(id,kind,diary_date,minute,zone_id,title,body,mood,place,favorite,
         created_ms,updated_ms,revision,book_id,ordinal,source_id)
        SELECT :chapterId,'CHAPTER',diary_date,minute,zone_id,title,body,mood,place,0,
         :now,:now,1,:bookId,:ordinal,id FROM document
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
        """,
    )
    suspend fun chapter(
        chapterId: String,
        bookId: String,
        ordinal: Int,
        id: String,
        rev: Long,
        now: Long,
    ): Long

    @Query(
        """
        UPDATE document SET diary_date=:date, minute=:minute, zone_id=:zone, title=:title,
         body=:body,mood=:mood,place=:place,updated_ms=:now,revision=revision+1
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
        """,
    )
    suspend fun applyDraft(
        id: String,
        date: String,
        minute: Int,
        zone: String,
        title: String,
        body: String,
        mood: String?,
        place: String?,
        now: Long,
        rev: Long,
    ): Int

    @Query(
        """
        UPDATE document SET diary_date=:date, minute=:minute, zone_id=:zone, title=:title,
         body=:body, mood=:mood, place=:place, updated_ms=:now, revision=revision+1
        WHERE id=:id AND kind='DRAFT' AND deleted_ms IS NULL AND revision=:rev
        """,
    )
    suspend fun updateDraft(
        id: String,
        date: String,
        minute: Int,
        zone: String,
        title: String,
        body: String,
        mood: String?,
        place: String?,
        now: Long,
        rev: Long,
    ): Int

    @Query(
        """
        UPDATE document SET kind='ENTRY', draft_of=NULL, base_revision=NULL, favorite=0,
         updated_ms=:now, revision=revision+1
        WHERE id=:id AND kind='DRAFT' AND deleted_ms IS NULL AND revision=:rev
        """,
    )
    suspend fun commitDraftAsNew(id: String, now: Long, rev: Long): Int

    @Query("DELETE FROM document WHERE id=:id AND kind='DRAFT' AND revision=:rev")
    suspend fun deleteDraft(id: String, rev: Long): Int

    @Query(
        """
        UPDATE document SET diary_date=:date, minute=:minute, zone_id=:zone, title=:title,
         body=:body, updated_ms=:now, revision=revision+1
        WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
        """,
    )
    suspend fun updateEntryContent(
        id: String,
        date: String,
        minute: Int,
        zone: String,
        title: String,
        body: String,
        now: Long,
        rev: Long,
    ): Int

    @Query(
        """SELECT id, ordinal, source_id AS sourceId, diary_date AS diaryDate, minute, title,
         substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,
         (SELECT COUNT(*) FROM document_image WHERE document_id=d.id) AS imageCount
        FROM document d WHERE kind='CHAPTER' AND book_id=:bookId ORDER BY ordinal ASC""",
    )
    suspend fun chapters(bookId: String): List<BookChapterRow>

    @Query("SELECT * FROM document WHERE book_id=:bookId AND ordinal=:ordinal AND kind='CHAPTER'")
    suspend fun chapterDocument(bookId: String, ordinal: Int): DocumentEntity?

    @Query(
        """SELECT id, diary_date AS diaryDate, minute, revision, title,
         substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,
         (SELECT COUNT(*) FROM document_image WHERE document_id=d.id) AS imageCount,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document d
        WHERE kind='ENTRY' AND deleted_ms IS NULL
         AND (:fromDate IS NULL OR diary_date>=:fromDate)
         AND (:toDate IS NULL OR diary_date<=:toDate)
         AND (:tag IS NULL OR EXISTS(SELECT 1 FROM document_tag WHERE document_id=d.id AND tag=:tag))
         AND (:afterDate IS NULL OR (diary_date>:afterDate
          OR (diary_date=:afterDate AND minute>:afterMinute)
          OR (diary_date=:afterDate AND minute=:afterMinute AND id>:afterId)))
        ORDER BY diary_date ASC, minute ASC, id ASC LIMIT :limit""",
    )
    suspend fun bookCandidates(
        fromDate: String?,
        toDate: String?,
        tag: String?,
        afterDate: String?,
        afterMinute: Int?,
        afterId: String?,
        limit: Int,
    ): List<BookCandidateRow>

    @Query(
        """SELECT id, diary_date AS diaryDate, minute, revision, title,
         substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
            8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,
         (SELECT COUNT(*) FROM document_image WHERE document_id=d.id) AS imageCount,
         (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
        FROM document d WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND draft_of IS NULL""",
    )
    suspend fun bookCandidate(id: String): BookCandidateRow?

    @Query(
        """SELECT DISTINCT i.sha256 FROM document_image i JOIN document d ON d.id=i.document_id
         WHERE d.kind='CHAPTER' AND d.book_id=:bookId""",
    )
    suspend fun bookHashes(bookId: String): List<String>
}
