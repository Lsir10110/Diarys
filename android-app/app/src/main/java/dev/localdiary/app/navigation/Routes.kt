package dev.localdiary.app.navigation

import android.net.Uri

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val TRASH = "trash"
    const val DRAFTS = "drafts"
    const val TURN_LAB = "turn_lab"
    const val DATA = "data"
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
}
