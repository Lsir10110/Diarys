package dev.localdiary.app.domain.model

data class TrashItem(
    val id: String,
    val revision: Long,
    val date: String,
    val minute: Int,
    val title: String,
    val preview: String,
    val deletedMs: Long,
    val thumb: String?,
    val favorite: Boolean,
)

data class RetainedBook(val id: String, val title: String, val copies: Int, val firstChapter: Int)

data class TrashVersion(val id: String, val revision: Long)

/** null sourceId means the entire bin, including rows beyond the current page. */
data class PurgePlan(
    val sourceId: String?,
    val versions: List<TrashVersion>,
    val books: List<RetainedBook>,
)

enum class TrashResult { SUCCESS, CHANGED, HAS_DRAFT, FAILED }
