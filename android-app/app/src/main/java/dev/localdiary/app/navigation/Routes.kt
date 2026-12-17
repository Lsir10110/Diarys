package dev.localdiary.app.navigation

import android.net.Uri

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val TRASH = "trash"
    const val DRAFTS = "drafts"
    const val TURN_LAB = "turn_lab"
    const val DATA = "data"
    const val READER_SETTINGS = "reader_settings"
    const val PRIVACY = "privacy"
    const val FAVORITES = "favorites"
    const val BOOK_DETAIL = "book/{bookId}"
    const val BOOK_CREATE = "book_create?entryId={entryId}"
    const val BOOK_RELATED = "books_related?sourceId={sourceId}"
    const val READER = "reader/{bookId}?ordinal={ordinal}"
    const val DETAIL = "detail/{entryId}"
    const val EDITOR = "editor?entryId={entryId}&draftId={draftId}&date={date}"

    fun detail(entryId: String): String = "detail/${Uri.encode(entryId)}"

    fun editor(
        entryId: String? = null,
        draftId: String? = null,
        date: String? = null,
    ): String {
        val encodedId = entryId?.let(Uri::encode) ?: ""
        val encodedDraftId = draftId?.let(Uri::encode) ?: ""
        val encodedDate = date?.let(Uri::encode) ?: ""
        return "editor?entryId=$encodedId&draftId=$encodedDraftId&date=$encodedDate"
    }

    fun bookDetail(bookId: String): String = "book/${Uri.encode(bookId)}"

    fun bookCreate(entryId: String? = null): String =
        "book_create?entryId=${entryId?.let(Uri::encode) ?: ""}"

    fun bookRelated(sourceId: String? = null): String =
        "books_related?sourceId=${sourceId?.let(Uri::encode) ?: ""}"

    fun reader(bookId: String, ordinal: Int? = null): String =
        "reader/${Uri.encode(bookId)}?ordinal=${ordinal ?: -1}"
}
