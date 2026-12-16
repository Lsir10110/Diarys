package dev.localdiary.app.feature.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.localdiary.app.R
import dev.localdiary.app.domain.DraftRules
import dev.localdiary.app.domain.model.ImageIssue
import dev.localdiary.app.domain.model.ImageSource
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkType
import java.io.IOException

@Composable
internal fun PhotoPicker(state: EditorUiState, viewModel: EditorViewModel) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val remaining = DraftRules.MAX_IMAGES - state.images.size
    fun receive(uris: List<Uri>) {
        viewModel.addImages(uris.take(DraftRules.MAX_IMAGES + 1).map { uri ->
            ImageSource {
                if (uri.scheme != "content") throw IOException()
                resolver.openInputStream(uri) ?: throw IOException()
            }
        })
    }
    // Both contracts fall back to ACTION_OPEN_DOCUMENT. Register even while restoring Room state.
    val single = rememberLauncherForActivityResult(remember { PickVisualMedia() }) { uri ->
        receive(listOfNotNull(uri))
    }
    val multi = rememberLauncherForActivityResult(remember(remaining) {
        PickMultipleVisualMedia(remaining.coerceAtLeast(2))
    }) { receive(it) }
    LaunchedEffect(state.pickerRequested) {
        if (!state.pickerRequested) return@LaunchedEffect
        viewModel.pickerLaunched()
        try {
            val request = PickVisualMediaRequest.Builder().setMediaType(PickVisualMedia.ImageOnly)
                .setOrderedSelection(true).build()
            if (remaining == 1) single.launch(request) else multi.launch(request)
        } catch (_: RuntimeException) {
            viewModel.pickerFailed()
        }
    }
    val issue = state.imageIssue ?: return
    if (state.imageBusy) return
    val message = when (issue) {
        ImageIssue.DUPLICATE -> R.string.photo_duplicate
        ImageIssue.LIMIT -> R.string.photo_limit
        ImageIssue.UNSUPPORTED -> R.string.photo_format
        ImageIssue.TOO_LARGE -> R.string.photo_large
        ImageIssue.READ_FAILED -> R.string.photo_unreadable
        ImageIssue.WRITE_FAILED -> R.string.photo_unsaved
        ImageIssue.PICKER_FAILED -> R.string.photo_picker_failed
    }
    val paused = state.waitingImages > 0
    AlertDialog(
        onDismissRequest = { if (!paused) viewModel.resolveImageIssue(false) },
        containerColor = Ink.colors.background,
        title = {
            Text(stringResource(if (paused) R.string.photo_not_added else R.string.photos_title),
                style = InkType.sectionHeading)
        },
        text = {
            Text(stringResource(message) + if (paused) stringResource(R.string.photo_waiting, state.waitingImages) else "")
        },
        confirmButton = {
            TextButton(onClick = { viewModel.resolveImageIssue(paused) }) {
                Text(stringResource(if (paused) R.string.action_retry else R.string.photo_ok))
            }
        },
        dismissButton = {
            if (paused) {
                TextButton(onClick = { viewModel.resolveImageIssue(false) }) {
                    Text(stringResource(R.string.photo_skip), color = Ink.colors.accent)
                }
            }
        },
    )
}
