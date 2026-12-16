package dev.localdiary.app.data.db.dao

import androidx.room.ColumnInfo

data class TimelineItem(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "diary_date")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "preview")
    val preview: String,
    @ColumnInfo(name = "mood")
    val mood: String?,
    @ColumnInfo(name = "favorite")
    val favorite: Boolean,
    @ColumnInfo(name = "thumb")
    val thumb: String?,
)

data class MonthCount(
    @ColumnInfo(name = "diary_date")
    val diaryDate: String,
    @ColumnInfo(name = "total")
    val total: Int,
)

data class SearchItem(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "diary_date")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "preview")
    val preview: String,
)

data class DraftListItem(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "draft_of")
    val draftOf: String?,
    @ColumnInfo(name = "diary_date")
    val diaryDate: String,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "preview")
    val preview: String,
    @ColumnInfo(name = "updated_ms")
    val updatedMs: Long,
    @ColumnInfo(name = "revision")
    val revision: Long,
    @ColumnInfo(name = "thumb")
    val thumb: String?,
)
