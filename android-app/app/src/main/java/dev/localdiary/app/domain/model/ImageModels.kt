package dev.localdiary.app.domain.model

import java.io.InputStream

/** Short-lived permission to read a selection. Never stored in the draft or saved state. */
fun interface ImageSource {
    fun open(): InputStream
}

enum class ImageIssue { LIMIT, DUPLICATE, TOO_LARGE, UNSUPPORTED, READ_FAILED, WRITE_FAILED, PICKER_FAILED }

sealed interface ImageAttachResult {
    data class Added(val hash: String, val save: DraftSaveResult.Success) : ImageAttachResult
    data class Rejected(val issue: ImageIssue) : ImageAttachResult
    data class SaveFailed(val save: DraftSaveResult) : ImageAttachResult
}
