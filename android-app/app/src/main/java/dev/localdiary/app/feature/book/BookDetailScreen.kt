package dev.localdiary.app.feature.book

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.BookDetail
import dev.localdiary.app.feature.editor.editorFieldColors
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType

@Composable
fun BookDetailRoute(
    repository: DiaryRepository,
    bookId: String,
    onBack: () -> Unit,
    onRead: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: BookDetailViewModel = viewModel(
        key = "book-detail-$bookId",
        factory = BookDetailViewModel.factory(repository, bookId),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }
    BookDetailScreen(
        state = state,
        onBack = onBack,
        onRetry = vm::refresh,
        onOpenRename = vm::openRename,
        onDismissRename = vm::dismissRename,
        onRenameTitleChange = vm::setRenameTitle,
        onConfirmRename = vm::confirmRename,
        onOpenDelete = vm::openDelete,
        onDismissDelete = vm::dismissDelete,
        onConfirmDelete = vm::confirmDelete,
        onDismissActionError = vm::dismissActionError,
        onRead = onRead,
        modifier = modifier,
    )
}

@Composable
internal fun BookDetailScreen(
    state: BookDetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenRename: () -> Unit,
    onDismissRename: () -> Unit,
    onRenameTitleChange: (String) -> Unit,
    onConfirmRename: () -> Unit,
    onOpenDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissActionError: () -> Unit,
    onRead: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val detail = state.detail
    Column(
        modifier.fillMaxSize().background(colors.background).systemBarsPadding(),
    ) {
        DiaryTopBar(
            title = stringResource(R.string.book_detail_title),
            onBack = onBack,
            backEnabled = !state.busy,
            actions = {
                if (detail != null && !state.missing) {
                    TextButton(
                        onClick = onOpenRename,
                        enabled = !state.busy && !state.deleted,
                        modifier = Modifier.testTag("book_rename"),
                    ) {
                        Text(stringResource(R.string.book_rename_action), style = InkType.chip, color = colors.primary)
                    }
                    TextButton(
                        onClick = onOpenDelete,
                        enabled = !state.busy && !state.deleted,
                        modifier = Modifier.testTag("book_delete"),
                    ) {
                        Text(stringResource(R.string.book_delete_action), style = InkType.chip, color = colors.accent)
                    }
                }
            },
        )
        state.actionError?.let { message ->
            Row(
                Modifier.fillMaxWidth().background(colors.panel)
                    .padding(horizontal = InkDimens.pagePadding(), vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(message), style = InkType.emptyBody, color = colors.accent)
                TextButton(onClick = onDismissActionError) {
                    Text(stringResource(R.string.book_problem_ok), style = InkType.chip, color = colors.primary)
                }
            }
        }
        when {
            state.missing -> {
                Column(
                    Modifier.fillMaxSize().padding(InkDimens.pagePadding()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.book_missing_title), style = InkType.sectionHeading, color = colors.ink)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.book_missing_caption),
                        style = InkType.emptyBody,
                        color = colors.muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            state.error && detail == null -> {
                Column(
                    Modifier.fillMaxSize().padding(InkDimens.pagePadding()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.book_load_error), color = colors.ink)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }
            detail == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            }
            else -> BookDetailContent(detail, onRead)
        }
    }
    if (state.renameOpen) {
        AlertDialog(
            onDismissRequest = onDismissRename,
            containerColor = colors.background,
            title = { Text(stringResource(R.string.book_rename_title), style = InkType.sectionHeading) },
            text = {
                Column {
                    OutlinedTextField(
                        value = state.renameTitle,
                        onValueChange = onRenameTitleChange,
                        singleLine = true,
                        label = { Text(stringResource(R.string.book_title_label), style = InkType.chip) },
                        isError = state.renameError != null,
                        colors = editorFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("book_rename_input"),
                    )
                    if (state.renameError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(state.renameError), style = InkType.chip, color = colors.accent)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmRename,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("book_rename_confirm"),
                ) {
                    Text(
                        stringResource(if (state.busy) R.string.book_saving else R.string.book_save),
                        color = colors.primary,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRename, enabled = !state.busy) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    if (state.deleteOpen) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = colors.background,
            title = { Text(stringResource(R.string.book_delete_title), style = InkType.sectionHeading) },
            text = { Text(stringResource(R.string.book_delete_caption), style = InkType.emptyBody, color = colors.muted) },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDelete,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("book_delete_confirm"),
                ) {
                    Text(stringResource(R.string.book_delete_confirm), color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete, enabled = !state.busy) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun BookDetailContent(detail: BookDetail, onRead: (Int?) -> Unit) {
    val colors = Ink.colors
    val summary = detail.summary
    LazyColumn(
        Modifier.fillMaxSize().testTag("book_detail"),
        contentPadding = PaddingValues(
            start = InkDimens.pagePadding(),
            end = InkDimens.pagePadding(),
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item("cover") {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BookCover(summary.title, summary.cover, Modifier.width(146.dp).height(206.dp))
                Spacer(Modifier.height(16.dp))
                Text(
                    summary.title,
                    style = InkType.wordmark,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        R.string.book_created_at,
                        DiaryDates.formatDate(
                            java.time.Instant.ofEpochMilli(summary.createdMs)
                                .atZone(java.time.ZoneId.systemDefault()).toLocalDate(),
                        ),
                    ),
                    style = InkType.chip,
                    color = colors.muted,
                )
                Text(
                    stringResource(R.string.book_count_summary, summary.chapterCount, summary.imageCount),
                    style = InkType.chip,
                    color = colors.muted,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    detail.progress?.let { stringResource(R.string.book_progress_line, it.ordinal + 1) }
                        ?: stringResource(R.string.book_not_started),
                    style = InkType.emptyBody,
                    color = colors.primary,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onRead(null) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("book_read"),
                ) {
                    Text(
                        stringResource(
                            if (detail.progress != null) R.string.reader_cover_continue else R.string.reader_cover_start,
                        ),
                        style = InkType.buttonPrimary,
                    )
                }
            }
        }
        item("tocHeader") {
            Spacer(Modifier.height(22.dp))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.book_chapters_title), style = InkType.sectionHeading, color = colors.ink)
                Text(
                    stringResource(R.string.book_count_summary, summary.chapterCount, summary.imageCount),
                    style = InkType.chip,
                    color = colors.muted,
                )
            }
            HorizontalDivider(color = colors.edge)
        }
        if (detail.chapters.isEmpty()) {
            item("emptyChapters") {
                Text(
                    stringResource(R.string.book_empty_chapters),
                    Modifier.padding(vertical = 18.dp),
                    style = InkType.emptyBody,
                    color = colors.muted,
                )
            }
        } else {
            items(detail.chapters, key = { it.id }) { chapter ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { onRead(chapter.ordinal) }
                        .padding(vertical = 10.dp)
                        .testTag("book_chapter_${chapter.ordinal}"),
                ) {
                    Text(
                        stringResource(R.string.book_chapter_number, chapter.ordinal + 1),
                        style = InkType.chip,
                        color = colors.primary,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        EntryRules.displayTitle(chapter.title, chapter.preview),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    val time = DiaryDates.formatDate(chapter.diaryDate) + " · " + DiaryDates.formatMinute(chapter.minute)
                    val line = if (chapter.imageCount > 0) {
                        time + " · " + stringResource(R.string.book_image_count, chapter.imageCount)
                    } else {
                        time
                    }
                    Text(line, style = InkType.chip, color = colors.muted)
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = colors.edge)
                }
            }
        }
    }
}
