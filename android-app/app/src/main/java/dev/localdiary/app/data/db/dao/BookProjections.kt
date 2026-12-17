package dev.localdiary.app.data.db.dao

import androidx.room.ColumnInfo

data class BookSummaryRow(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "cover")
    val cover: String,
    @ColumnInfo(name = "createdMs")
    val createdMs: Long,
    @ColumnInfo(name = "chapterCount")
    val chapterCount: Int,
    @ColumnInfo(name = "imageCount")
    val imageCount: Int,
)

data class BookChapterRow(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "ordinal")
    val ordinal: Int,
    @ColumnInfo(name = "sourceId")
    val sourceId: String?,
    @ColumnInfo(name = "diaryDate")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "preview")
    val preview: String,
    @ColumnInfo(name = "imageCount")
    val imageCount: Int,
)

data class BookCandidateRow(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "diaryDate")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "revision")
    val revision: Long,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "preview")
    val preview: String,
    @ColumnInfo(name = "imageCount")
    val imageCount: Int,
    @ColumnInfo(name = "thumb")
    val thumb: String?,
)
