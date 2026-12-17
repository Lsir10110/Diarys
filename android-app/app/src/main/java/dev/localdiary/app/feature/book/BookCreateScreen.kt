package dev.localdiary.app.feature.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.BookCandidate
import dev.localdiary.app.domain.model.BookPickQuery
import dev.localdiary.app.feature.editor.editorFieldColors
import dev.localdiary.app.ui.components.DiaryThumbnail
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType

@Composable
fun BookCreateRoute(
    repository: DiaryRepository,
    initialEntryId: String?,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: BookCreateViewModel = viewModel(
        key = "book-create-${initialEntryId ?: "new"}",
        factory = BookCreateViewModel.factory(repository, initialEntryId),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.submitting) { }
    LaunchedEffect(state.createdBookId) {
        state.createdBookId?.let(onCreated)
    }
    BookCreateScreen(
        state = state,
        onBack = onBack,
        onTitleChange = vm::setTitle,
        onCoverChange = vm::setCover,
        onToggle = vm::toggle,
        onMoveUp = vm::moveUp,
        onMoveDown = vm::moveDown,
        onRemoveSelected = vm::removeSelected,
        onClearSelected = vm::clearSelected,
        onApplyFilter = vm::applyFilter,
        onRetry = vm::retry,
        onLoadMore = vm::loadMore,
        onSubmit = vm::submit,
        onDismissValidation = vm::dismissValidation,
        onDismissNotice = vm::dismissNotice,
        onDismissIssue = vm::dismissIssue,
        modifier = modifier,
    )
}

@Composable
internal fun BookCreateScreen(
    state: BookCreateUiState,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onCoverChange: (String) -> Unit,
    onToggle: (BookCandidate) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onRemoveSelected: (String) -> Unit,
    onClearSelected: () -> Unit,
    onApplyFilter: (BookPickQuery) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onSubmit: () -> Unit,
    onDismissValidation: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissIssue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val padding = InkDimens.pagePadding()
    var showFilter by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().background(colors.background).systemBarsPadding().imePadding(),
    ) {
        DiaryTopBar(
            title = stringResource(
                if (state.adding) R.string.book_create_add_title else R.string.book_create_title,
            ),
            onBack = onBack,
            backEnabled = !state.submitting,
        )
        if (state.submitting) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.primary)
        }
        state.notice?.let { message ->
            NoticeBar(stringResource(message), onDismiss = onDismissNotice)
        }
        state.validationMessage?.let { message ->
            NoticeBar(stringResource(message), onDismiss = onDismissValidation)
        }
        LazyColumn(
            Modifier.weight(1f).testTag("book_create_list"),
            contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
        ) {
            item("title") {
                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    singleLine = true,
                    label = { Text(stringResource(R.string.book_title_label), style = InkType.chip) },
                    placeholder = { Text(stringResource(R.string.book_title_placeholder), style = InkType.chip) },
                    supportingText = {
                        Text(
                            "${state.title.length} / ${BookRules.MAX_TITLE_LENGTH}",
                            style = InkType.chip,
                            color = colors.muted,
                        )
                    },
                    colors = editorFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("book_title_input"),
                )
            }
            item("cover") {
                Column(Modifier.padding(top = 2.dp, bottom = 10.dp)) {
                    Text(
                        stringResource(R.string.book_cover_section),
                        style = InkType.chip,
                        color = colors.muted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookRules.covers.forEach { cover ->
                            val label = when (cover) {
                                BookRules.COVER_CLOTH_GREEN -> R.string.book_cover_green
                                BookRules.COVER_CLOTH_RED -> R.string.book_cover_red
                                else -> R.string.book_cover_cloth
                            }
                            CoverChoice(
                                cover = cover,
                                label = stringResource(label),
                                selected = state.cover == cover,
                                onClick = { onCoverChange(cover) },
                            )
                        }
                    }
                }
            }
            item("selectedHeader") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.book_selected_heading),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    if (state.selected.isNotEmpty()) {
                        TextButton(
                            onClick = onClearSelected,
                            enabled = !state.submitting,
                            modifier = Modifier.testTag("book_clear_selected"),
                        ) {
                            Text(stringResource(R.string.book_clear_selected), style = InkType.chip, color = colors.primary)
                        }
                    }
                }
                Text(
                    if (state.selected.isEmpty()) stringResource(R.string.book_selected_empty)
                    else stringResource(
                        R.string.book_selected_summary,
                        state.selected.size,
                        state.selected.sumOf { it.imageCount },
                    ),
                    style = InkType.chip,
                    color = colors.muted,
                )
            }
            if (state.selected.isNotEmpty()) {
                itemsIndexed(state.selected, key = { _, item -> "selected-${item.entryId}" }) { index, item ->
                    SelectedRow(
                        item = item,
                        index = index,
                        lastIndex = state.selected.lastIndex,
                        enabled = !state.submitting,
                        onMoveUp = { onMoveUp(item.entryId) },
                        onMoveDown = { onMoveDown(item.entryId) },
                        onRemove = { onRemoveSelected(item.entryId) },
                    )
                    HorizontalDivider(color = colors.edge)
                }
            }
            item("candidatesHeader") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.book_candidates_heading),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.query != BookPickQuery()) {
                            TextButton(
                                onClick = { onApplyFilter(BookPickQuery()) },
                                enabled = !state.submitting,
                            ) {
                                Text(stringResource(R.string.book_filter_clear), style = InkType.chip, color = colors.primary)
                            }
                        }
                        TextButton(
                            onClick = { showFilter = true },
                            enabled = !state.submitting,
                            modifier = Modifier.testTag("book_filter_button"),
                        ) {
                            Text(stringResource(R.string.book_filter_action), style = InkType.chip, color = colors.primary)
                        }
                    }
                }
            }
            when {
                state.loading -> item("loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.primary)
                    }
                }
                state.listError -> item("listError") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.book_candidates_error), style = InkType.emptyBody, color = colors.muted)
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                    }
                }
                state.candidates.isEmpty() -> item("empty") {
                    Text(
                        stringResource(R.string.book_candidates_empty),
                        Modifier.padding(vertical = 20.dp),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                }
                else -> items(state.candidates, key = { "candidate-${it.entryId}" }) { candidate ->
                    CandidateRow(
                        candidate = candidate,
                        checked = state.selected.any { it.entryId == candidate.entryId },
                        enabled = !state.submitting,
                        onToggle = { onToggle(candidate) },
                    )
                    HorizontalDivider(color = colors.edge)
                }
            }
            if (!state.loading && !state.listError && state.next != null) {
                item("more") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (state.moreError) {
                            Text(stringResource(R.string.book_candidates_error), style = InkType.chip, color = colors.accent)
                        }
                        TextButton(
                            onClick = onLoadMore,
                            enabled = !state.loadingMore && !state.submitting,
                            modifier = Modifier.testTag("book_load_more"),
                        ) {
                            if (state.loadingMore) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                            } else {
                                Text(stringResource(R.string.book_load_more), style = InkType.buttonSecondary, color = colors.primary)
                            }
                        }
                    }
                }
            }
            item("spacer") { Spacer(Modifier.height(12.dp)) }
        }
        HorizontalDivider(color = colors.edge)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = padding, vertical = 8.dp),
        ) {
            Text(
                if (state.selected.isEmpty()) stringResource(R.string.book_selected_empty)
                else stringResource(
                    R.string.book_selected_summary,
                    state.selected.size,
                    state.selected.sumOf { it.imageCount },
                ),
                style = InkType.chip,
                color = colors.muted,
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onSubmit,
                enabled = !state.submitting,
                modifier = Modifier.fillMaxWidth().heightIn(min = InkDimens.primaryButtonMinHeight)
                    .testTag("book_submit"),
            ) {
                Text(
                    stringResource(if (state.submitting) R.string.book_submitting else R.string.book_submit),
                    style = InkType.buttonPrimary,
                )
            }
        }
    }
    if (showFilter) {
        BookFilterDialog(
            query = state.query,
            tags = state.tags,
            onDismiss = { showFilter = false },
            onApply = {
                showFilter = false
                onApplyFilter(it)
            },
        )
    }
    state.issue?.let { issue ->
        AlertDialog(
            onDismissRequest = onDismissIssue,
            containerColor = colors.background,
            title = { Text(stringResource(issue.title), style = InkType.sectionHeading) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.book_problem_caption),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                    Spacer(Modifier.height(8.dp))
                    issue.names.forEach { name ->
                        Text("· $name", style = InkType.emptyBody, color = colors.ink)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissIssue, modifier = Modifier.testTag("book_problem_ok")) {
                    Text(stringResource(R.string.book_problem_ok), color = colors.primary)
                }
            },
        )
    }
}

@Composable
private fun NoticeBar(text: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Ink.colors.panel)
            .padding(horizontal = InkDimens.pagePadding(), vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, Modifier.weight(1f), style = InkType.emptyBody, color = Ink.colors.accent)
        TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.book_problem_ok), style = InkType.chip, color = Ink.colors.primary)
        }
    }
}

@Composable
private fun CoverChoice(
    cover: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Ink.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(InkRadius.base),
        color = if (selected) colors.primary else colors.panel,
        modifier = Modifier.heightIn(min = 48.dp).testTag("book_cover_$cover"),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp, 30.dp).background(
                    bookCoverColor(cover),
                    RoundedCornerShape(3.dp),
                ),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = InkType.chip,
                color = if (selected) colors.onPrimary else colors.ink,
            )
        }
    }
}

@Composable
private fun SelectedRow(
    item: BookCandidate,
    index: Int,
    lastIndex: Int,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = Ink.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("book_selected_${item.entryId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${index + 1}.", Modifier.width(26.dp), style = InkType.chip, color = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(
                EntryRules.displayTitle(item.title, item.preview),
                style = InkType.buttonSecondary,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                DiaryDates.formatDate(item.diaryDate) + " · " + DiaryDates.formatMinute(item.minute),
                style = InkType.chip,
                color = colors.muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onMoveUp,
                    enabled = enabled && index > 0,
                    modifier = Modifier.heightIn(min = InkDimens.iconButton).testTag("book_up_${item.entryId}"),
                ) {
                    Text(stringResource(R.string.book_move_up), style = InkType.chip)
                }
                TextButton(
                    onClick = onMoveDown,
                    enabled = enabled && index < lastIndex,
                    modifier = Modifier.heightIn(min = InkDimens.iconButton).testTag("book_down_${item.entryId}"),
                ) {
                    Text(stringResource(R.string.book_move_down), style = InkType.chip)
                }
                TextButton(
                    onClick = onRemove,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = InkDimens.iconButton).testTag("book_remove_${item.entryId}"),
                ) {
                    Text(stringResource(R.string.book_remove), style = InkType.chip, color = colors.accent)
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(
    candidate: BookCandidate,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = Ink.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = 7.dp).testTag("book_candidate_${candidate.entryId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { if (enabled) onToggle() }, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                DiaryDates.formatDate(candidate.diaryDate) + " · " + DiaryDates.formatMinute(candidate.minute),
                style = InkType.chip,
                color = colors.primary,
            )
            Text(
                EntryRules.displayTitle(candidate.title, candidate.preview),
                style = InkType.buttonSecondary,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (candidate.preview.isNotBlank()) {
                Text(
                    candidate.preview,
                    style = InkType.emptyBody,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (candidate.imageCount > 0) {
                Text(
                    stringResource(R.string.book_image_count, candidate.imageCount),
                    style = InkType.chip,
                    color = colors.muted,
                )
            }
        }
        candidate.thumb?.let { DiaryThumbnail(it) }
    }
}

@Composable
private fun BookFilterDialog(
    query: BookPickQuery,
    tags: List<String>,
    onDismiss: () -> Unit,
    onApply: (BookPickQuery) -> Unit,
) {
    val colors = Ink.colors
    var from by remember(query) { mutableStateOf(query.from?.let(DiaryDates::formatDate).orEmpty()) }
    var to by remember(query) { mutableStateOf(query.to?.let(DiaryDates::formatDate).orEmpty()) }
    var tag by remember(query) { mutableStateOf(query.tag) }
    var error by remember(query) { mutableStateOf<Int?>(null) }
    val allTags = remember(query.tag, tags) { (listOfNotNull(query.tag) + tags).distinct() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.background,
        title = { Text(stringResource(R.string.book_filter_title), style = InkType.sectionHeading) },
        text = {
            Column {
                OutlinedTextField(
                    value = from,
                    onValueChange = { from = it; error = null },
                    singleLine = true,
                    label = { Text(stringResource(R.string.book_filter_from), style = InkType.chip) },
                    colors = editorFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("book_filter_from"),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = to,
                    onValueChange = { to = it; error = null },
                    singleLine = true,
                    label = { Text(stringResource(R.string.book_filter_to), style = InkType.chip) },
                    colors = editorFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("book_filter_to"),
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.book_filter_tag), style = InkType.chip, color = colors.muted)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChoice(
                        label = stringResource(R.string.book_filter_all_tags),
                        active = tag == null,
                        onClick = { tag = null },
                    )
                    allTags.forEach { option ->
                        FilterChoice(
                            label = "#$option",
                            active = tag == option,
                            onClick = { tag = option },
                        )
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(it), style = InkType.chip, color = colors.accent)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedFrom = if (from.isBlank()) null else DiaryDates.parseDate(from)
                val parsedTo = if (to.isBlank()) null else DiaryDates.parseDate(to)
                val invalid = (from.isNotBlank() && parsedFrom == null) ||
                    (to.isNotBlank() && parsedTo == null) ||
                    (parsedFrom != null && parsedTo != null && parsedFrom > parsedTo)
                if (invalid) error = R.string.book_filter_error
                else onApply(BookPickQuery(parsedFrom, parsedTo, tag))
            }) {
                Text(stringResource(R.string.book_filter_apply), color = colors.primary)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                TextButton(onClick = { onApply(BookPickQuery()) }) {
                    Text(stringResource(R.string.book_filter_clear), color = colors.primary)
                }
            }
        },
    )
}

@Composable
private fun FilterChoice(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) Ink.colors.primary else Ink.colors.panel,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            style = InkType.chip,
            color = if (active) Ink.colors.onPrimary else Ink.colors.ink,
            maxLines = 1,
        )
    }
}
