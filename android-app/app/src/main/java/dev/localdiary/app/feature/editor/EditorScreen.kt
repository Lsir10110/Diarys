package dev.localdiary.app.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.IconButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import dev.localdiary.app.domain.DraftRules
import dev.localdiary.app.ui.components.DiaryPhotos
import androidx.compose.runtime.key
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.ui.theme.InkDimens
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EditorRoute(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    entryId: String?,
    draftId: String?,
    initialDate: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenEntry: (String) -> Unit = {},
    sessions: EditorSessions? = null,
) {
    val viewModel: EditorViewModel = viewModel(
        key = "editor-${draftId ?: entryId ?: "new"}-${initialDate ?: ""}",
        factory = EditorViewModel.factory(
            repository = repository,
            clockProvider = clockProvider,
            entryId = entryId,
            draftId = draftId,
            initialDate = initialDate,
            sessions = sessions,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val maintenanceFlow = remember(sessions) { sessions?.maintenance ?: MutableStateFlow(false) }
    val maintenance by maintenanceFlow.collectAsStateWithLifecycle()
    PhotoPicker(state, viewModel)
    var navigated by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.savedEntryId) {
        val savedId = state.savedEntryId
        if (savedId != null && !navigated) {
            navigated = true
            onSaved(savedId)
        }
    }
    LaunchedEffect(state.exitNow) {
        if (state.exitNow) {
            viewModel.consumeExitNow()
            onBack()
        }
    }
    LaunchedEffect(state.viewOriginalId) {
        val originalId = state.viewOriginalId
        if (originalId != null) {
            viewModel.consumeViewOriginal()
            onOpenEntry(originalId)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    Box(modifier = modifier.fillMaxSize()) {
        EditorScreen(
            state = state,
            clockProvider = clockProvider,
            titleState = viewModel.titleState,
            blocks = viewModel.blocks,
            onCaption = viewModel::changeCaption,
            titleInputTransformation = viewModel.titleInputTransformation,
            bodyInputTransformation = viewModel.bodyInputTransformation,
            onMetadata = viewModel::onMetadataChange,
            onPick = viewModel::requestPicker,
            onMove = viewModel::moveImage,
            onRemove = viewModel::removeImage,
            onDateChange = viewModel::onDateChange,
            onTimeChange = viewModel::onTimeChange,
            onComplete = viewModel::complete,
            onRequestExit = viewModel::requestExit,
            onDismissExitPrompt = viewModel::dismissExitPrompt,
            onKeepDraft = viewModel::keepDraftAndExit,
            onDiscardAndExit = viewModel::discardAndExit,
            onDismissConflict = viewModel::dismissConflict,
            onSaveAsNew = viewModel::saveAsNewFromConflict,
            onViewOriginal = viewModel::viewOriginalFromConflict,
            onBack = onBack,
            onRetry = viewModel::retryLoad,
            onRetrySave = viewModel::retrySave,
            onContinueExisting = viewModel::continueExisting,
            onDiscardExisting = viewModel::discardExisting,
            modifier = Modifier.fillMaxSize(),
        )
        if (maintenance) {
            Surface(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                color = Color.Black.copy(alpha = 0.45f),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Ink.colors.background, strokeWidth = 2.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            stringResource(R.string.backup_paused_for_maintenance),
                            style = InkType.emptyBody,
                            color = Ink.colors.background,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EditorScreen(
    state: EditorUiState,
    clockProvider: ClockProvider,
    titleState: TextFieldState,
    blocks: EditorBlocks,
    onCaption: (Int, String) -> Unit,
    titleInputTransformation: InputTransformation,
    bodyInputTransformation: InputTransformation,
    onMetadata: (String?, String?, List<String>) -> Unit,
    onPick: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onComplete: () -> Unit,
    onRequestExit: () -> Unit,
    onDismissExitPrompt: () -> Unit,
    onKeepDraft: () -> Unit,
    onDiscardAndExit: () -> Unit,
    onDismissConflict: () -> Unit,
    onSaveAsNew: () -> Unit,
    onViewOriginal: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onRetrySave: () -> Unit,
    onContinueExisting: () -> Unit,
    onDiscardExisting: () -> Unit,
) {
    val colors = Ink.colors
    val focusManager = LocalFocusManager.current
    val isEditing = state.draftOf != null
    val loadFailedWithoutData = state.error in setOf(EditorError.LOAD_FAILED, EditorError.BUSY) &&
        !state.loading &&
        state.draftId == null

    val canEdit = !state.loading && !state.missing && !loadFailedWithoutData && !state.resumePrompt
    val back = { if (canEdit) onRequestExit() else onBack() }
    BackHandler(enabled = true) { if (!state.completing) back() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding(),
    ) {
        DiaryTopBar(
            title = stringResource(
                if (isEditing) R.string.editor_title_edit else R.string.editor_title_new,
            ),
            onBack = back,
            backEnabled = !state.completing && !state.imageBusy,
            actions = {
                if (canEdit) {
                    TextButton(
                        onClick = {
                            focusManager.clearFocus()
                            onComplete()
                        },
                        enabled = !state.completing && !state.imageBusy && state.waitingImages == 0 && state.savedEntryId == null,
                    ) {
                        Text(
                            stringResource(if (state.completing) R.string.editor_completing else R.string.editor_complete),
                            style = InkType.buttonPrimary,
                            color = colors.primary,
                        )
                    }
                }
            },
        )
        when {
            state.loading -> {
                EditorCenteredMessage {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.editor_loading),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                }
            }
            state.missing -> {
                EditorCenteredMessage {
                    Text(
                        text = stringResource(R.string.editor_error_missing),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(16.dp))
                    EditorActionButton(
                        text = stringResource(R.string.action_back),
                        onClick = onBack,
                    )
                }
            }
            loadFailedWithoutData -> {
                EditorCenteredMessage {
                    Text(
                        text = stringResource(state.error!!.messageRes()),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(16.dp))
                    EditorActionButton(
                        text = stringResource(R.string.action_retry),
                        onClick = onRetry,
                    )
                }
            }
            state.resumePrompt -> {
                AlertDialog(
                    onDismissRequest = { if (!state.completing) onBack() },
                    containerColor = colors.background,
                    title = { Text(stringResource(R.string.resume_title), style = InkType.sectionHeading) },
                    text = {
                        Text(
                            stringResource(state.error?.messageRes() ?: R.string.resume_caption),
                            color = if (state.error == null) colors.muted else colors.accent,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = onContinueExisting, enabled = !state.completing) {
                            Text(stringResource(R.string.editor_exit_continue))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDiscardExisting, enabled = !state.completing) {
                            Text(stringResource(R.string.discard_existing), color = colors.accent)
                        }
                    },
                )
            }
            else -> {
                EditorForm(
                    state = state,
                    clockProvider = clockProvider,
                    titleState = titleState,
                    blocks = blocks,
                    onCaption = onCaption,
                    titleInputTransformation = titleInputTransformation,
                    bodyInputTransformation = bodyInputTransformation,
                    onMetadata = onMetadata,
                    onPick = onPick,
                    onMove = onMove,
                    onRemove = onRemove,
                    onDateChange = onDateChange,
                    onTimeChange = onTimeChange,
                    onRetrySave = onRetrySave,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (state.exitPrompt) {
        AlertDialog(
            onDismissRequest = onDismissExitPrompt,
            containerColor = colors.background,
            title = {
                Text(
                    text = stringResource(R.string.editor_exit_title),
                    style = InkType.sectionHeading,
                    color = colors.ink,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.editor_exit_caption),
                    style = InkType.emptyBody,
                    color = colors.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = onKeepDraft) {
                    Text(
                        text = stringResource(R.string.editor_exit_keep),
                        color = colors.primary,
                    )
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = onDismissExitPrompt) {
                        Text(
                            text = stringResource(R.string.editor_exit_continue),
                            color = colors.primary,
                        )
                    }
                    TextButton(onClick = onDiscardAndExit) {
                        Text(
                            text = stringResource(R.string.editor_exit_discard),
                            color = colors.accent,
                        )
                    }
                }
            },
        )
    }

    val conflict = state.conflict
    if (conflict != null) {
        AlertDialog(
            onDismissRequest = onDismissConflict,
            containerColor = colors.background,
            title = {
                Text(
                    text = stringResource(R.string.editor_conflict_title),
                    style = InkType.sectionHeading,
                    color = colors.ink,
                )
            },
            text = {
                val savedAt = formatSavedTime(conflict.savedAtMs, clockProvider.zone())
                val updatedAt = conflict.currentUpdatedMs
                    ?.let { formatSavedTime(it, clockProvider.zone()) }
                    ?: stringResource(R.string.editor_conflict_unknown_time)
                Text(
                    text = stringResource(
                        R.string.editor_conflict_caption,
                        savedAt,
                        updatedAt,
                    ),
                    style = InkType.emptyBody,
                    color = colors.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = onSaveAsNew) {
                    Text(
                        text = stringResource(R.string.editor_conflict_save_new),
                        color = colors.primary,
                    )
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = onDismissConflict) {
                        Text(
                            text = stringResource(R.string.editor_conflict_keep),
                            color = colors.primary,
                        )
                    }
                    TextButton(
                        onClick = onViewOriginal,
                        enabled = state.draftOf != null,
                    ) {
                        Text(
                            text = stringResource(R.string.editor_conflict_view_original),
                            color = colors.accent,
                        )
                    }
                }
            },
        )
    }
}

private fun formatSavedTime(ms: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
        .format(Instant.ofEpochMilli(ms).atZone(zone))

@Composable
private fun EditorCenteredMessage(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 23.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
private fun EditorActionButton(
    text: String,
    onClick: () -> Unit,
) {
    val colors = Ink.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(InkRadius.base),
        color = colors.primary,
        contentColor = colors.onPrimary,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            style = InkType.buttonPrimary,
        )
    }
}

@Composable
private fun EditorForm(
    state: EditorUiState,
    clockProvider: ClockProvider,
    titleState: TextFieldState,
    blocks: EditorBlocks,
    onCaption: (Int, String) -> Unit,
    titleInputTransformation: InputTransformation,
    bodyInputTransformation: InputTransformation,
    onMetadata: (String?, String?, List<String>) -> Unit,
    onPick: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onRetrySave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val focusManager = LocalFocusManager.current
    val horizontalPadding = InkDimens.pagePadding()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val sheetHeight = with(LocalDensity.current) {
        val reserved = 278.dp
        (windowHeight.toDp() - reserved).coerceAtLeast(128.dp)
    }
    val inputEnabled = !state.completing && !state.imageBusy && state.waitingImages == 0 && state.savedEntryId == null
    val titleStyle = MaterialTheme.typography.headlineMedium.copy(
        fontSize = 26.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.ink,
    )
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = 32.sp,
        color = colors.ink,
    )

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = horizontalPadding),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(enabled = inputEnabled) {
                        focusManager.clearFocus()
                        dialog = "date"
                    }.heightIn(min = 48.dp).testTag("editor_date"),
                ) {
                    Icon(painterResource(R.drawable.ic_calendar), stringResource(R.string.editor_date_label),
                        Modifier.size(17.dp), tint = colors.muted)
                    Spacer(Modifier.width(7.dp))
                    val date = requireNotNull(state.diaryDate)
                    Text(
                        stringResource(R.string.editor_date_display, date.year, date.monthValue, date.dayOfMonth),
                        style = InkType.chip, color = colors.muted,
                    )
                }
                TextButton(onClick = {
                    focusManager.clearFocus()
                    dialog = "time"
                }, enabled = inputEnabled, modifier = Modifier.testTag("editor_time")) {
                    Text(state.timeText, style = InkType.chip, color = colors.muted)
                }
            }
            val details = listOfNotNull(EntryRules.moodLabel(state.mood), state.place) +
                state.tags.map { "#$it" }
            if (details.isNotEmpty()) {
                Text(details.joinToString("  ·  "), style = InkType.chip.copy(lineHeight = 21.sp),
                    color = colors.primary, modifier = Modifier.padding(bottom = 8.dp))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            ) {
                if (titleState.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.editor_title_placeholder),
                        style = titleStyle.copy(color = colors.muted),
                    )
                }
                BasicTextField(
                    state = titleState,
                    inputTransformation = titleInputTransformation,
                    enabled = inputEnabled,
                    modifier = Modifier.fillMaxWidth().testTag("editor_title"),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = titleStyle,
                    cursorBrush = SolidColor(colors.accent),
                )
            }
            if (titleState.text.length >= EntryRules.MAX_TITLE_LENGTH - 10 ||
                state.error == EditorError.TITLE_TOO_LONG
            ) {
                Text(
                    stringResource(R.string.editor_count, titleState.text.length, EntryRules.MAX_TITLE_LENGTH),
                    style = InkType.chip, color = colors.muted,
                )
            }
            Spacer(Modifier.height(14.dp))
            DiaryPhotos(blocks.images, editable = true, enabled = inputEnabled,
                onMove = onMove, onRemove = onRemove, caption = blocks::caption, onCaption = onCaption,
                textBlock = { index ->
                    val bodyState = blocks.fields[index]
                    key(bodyState) {
                        val minHeight = when {
                            blocks.images.isEmpty() -> sheetHeight
                            index == blocks.images.size -> 96.dp
                            else -> 36.dp
                        }
                        val requester = remember { FocusRequester() }
                        LaunchedEffect(inputEnabled, blocks.focusAfterEdit) {
                            if (inputEnabled && blocks.focusAfterEdit === bodyState) {
                                withFrameNanos { }
                                requester.requestFocus()
                                blocks.focusAfterEdit = null
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = minHeight)
                                .drawBehind {
                                    // Keep the ruling on the same baseline grid as the text, even at large font scales.
                                    val step = bodyStyle.lineHeight.toPx().coerceAtLeast(1f)
                                    val first = ((scroll.value - windowHeight).coerceAtLeast(0) / step).toInt() + 1
                                    val last = (minOf(size.height, scroll.value + windowHeight.toFloat()) / step).toInt()
                                    for (line in first..last) {
                                        val y = line * step - 0.5f
                                        drawLine(colors.edge, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                                    }
                                },
                        ) {
                            if (bodyState.text.isEmpty() && blocks.images.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.editor_body_placeholder),
                                    style = bodyStyle.copy(color = colors.muted),
                                )
                            }
                            BasicTextField(
                                state = bodyState,
                                inputTransformation = bodyInputTransformation,
                                enabled = inputEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = minHeight)
                                    .focusRequester(requester)
                                    .onFocusChanged { if (it.isFocused) blocks.focused(index) }
                                    .testTag(if (index == 0) "editor_body" else "editor_body_$index"),
                                textStyle = bodyStyle,
                                cursorBrush = SolidColor(colors.accent),
                            )
                        }
                    }
                },
            )
            Spacer(Modifier.height(24.dp))
        }
        HorizontalDivider(color = colors.edge)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 10.dp),
        ) {
            state.error?.let { Text(stringResource(it.messageRes()), style = InkType.chip, color = colors.accent) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    focusManager.clearFocus()
                    onPick()
                }, enabled = inputEnabled && state.images.size < DraftRules.MAX_IMAGES,
                    modifier = Modifier.testTag("photo_add")) {
                    Icon(painterResource(R.drawable.ic_photo), stringResource(R.string.photo_add),
                        Modifier.size(22.dp), tint = if (state.images.size < DraftRules.MAX_IMAGES) colors.primary else colors.muted)
                }
                MetadataTools(state, inputEnabled) {
                    focusManager.clearFocus()
                    dialog = it
                }
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.editor_words, state.bodyLength),
                    style = InkType.chip,
                    color = colors.muted,
                    modifier = Modifier.widthIn(max = 116.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val status = when {
                    state.processingCount > 0 -> stringResource(R.string.photo_processing, state.processingIndex, state.processingCount)
                    state.imageBusy -> stringResource(R.string.editor_status_saving)
                    else -> editorStatusText(state, clockProvider.zone())
                }
                Text(
                    text = status.orEmpty(),
                    style = InkType.chip,
                    color = if (state.staleBase) colors.accent else colors.muted,
                    modifier = Modifier.weight(1f),
                )
                if (state.error == EditorError.SAVE_FAILED && state.pending) {
                    TextButton(onClick = onRetrySave) {
                        Text(stringResource(R.string.action_retry), color = colors.primary)
                    }
                }
            }
            if (blocks.length >= EntryRules.MAX_BODY_LENGTH - 100 ||
                state.error == EditorError.BODY_TOO_LONG
            ) {
                Text(stringResource(R.string.editor_count, blocks.length, EntryRules.MAX_BODY_LENGTH),
                    style = InkType.chip, color = colors.muted)
            }
        }
    }
    if (dialog in listOf("mood", "place", "tags")) {
        EntryMetadataDialog(requireNotNull(dialog), state, { dialog = null }) { mood, place, tags ->
            onMetadata(mood, place, tags)
            dialog = null
        }
    } else if (dialog != null) {
        val isDate = dialog == "date"
        MetadataDialog(
            isDate = isDate,
            initial = if (isDate) state.dateText else state.timeText,
            onCancel = { dialog = null },
            onConfirm = {
                if (isDate) onDateChange(it) else onTimeChange(it)
                dialog = null
            },
        )
    }
}

@Composable
internal fun MetadataDialog(isDate: Boolean, initial: String, onCancel: () -> Unit, onConfirm: (String) -> Unit) {
    var value by rememberSaveable(initial, isDate) { mutableStateOf(initial) }
    val valid = if (isDate) DiaryDates.parseDate(value) != null else DiaryDates.parseMinute(value) != null
    val label = stringResource(if (isDate) R.string.editor_date_label else R.string.editor_time_label)
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Ink.colors.background,
        title = { Text(label, style = InkType.sectionHeading) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= 12) value = it },
                singleLine = true,
                isError = !valid,
                label = { Text(if (isDate) "yyyy-MM-dd" else stringResource(R.string.editor_time_placeholder)) },
                supportingText = {
                    if (!valid) Text(stringResource(if (isDate) R.string.editor_error_date else R.string.editor_error_time))
                },
                colors = editorFieldColors(),
                modifier = Modifier.testTag("metadata_input"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = valid) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun editorStatusText(state: EditorUiState, zone: ZoneId): String? = when {
    state.saving -> stringResource(R.string.editor_status_saving)
    state.pending -> stringResource(R.string.editor_status_dirty)
    state.staleBase -> stringResource(R.string.editor_status_stale)
    state.savedAtMs != null -> stringResource(
        if (state.restored) R.string.editor_status_restored_saved else R.string.editor_status_saved,
        formatSavedTime(state.savedAtMs, zone),
    )
    state.restored -> stringResource(R.string.editor_status_restored)
    else -> null
}

@Composable
internal fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Ink.colors.ink,
    unfocusedTextColor = Ink.colors.ink,
    disabledTextColor = Ink.colors.ink.copy(alpha = 0.6f),
    cursorColor = Ink.colors.accent,
    focusedBorderColor = Ink.colors.primary,
    unfocusedBorderColor = Ink.colors.edge,
    disabledBorderColor = Ink.colors.edge,
    focusedLabelColor = Ink.colors.primary,
    unfocusedLabelColor = Ink.colors.muted,
    disabledLabelColor = Ink.colors.muted.copy(alpha = 0.6f),
    focusedPlaceholderColor = Ink.colors.muted,
    unfocusedPlaceholderColor = Ink.colors.muted,
    disabledPlaceholderColor = Ink.colors.muted.copy(alpha = 0.6f),
)

@StringRes
private fun EditorError.messageRes(): Int = when (this) {
    EditorError.BUSY -> R.string.editor_busy
    EditorError.COMPOSING -> R.string.editor_composing
    EditorError.MISSING_IMAGE -> R.string.photo_commit_failed
    EditorError.EMPTY -> R.string.editor_error_empty
    EditorError.TITLE_TOO_LONG -> R.string.editor_error_title_too_long
    EditorError.TITLE_INVALID -> R.string.editor_error_title_invalid
    EditorError.BODY_TOO_LONG -> R.string.editor_error_body_too_long
    EditorError.BODY_INVALID -> R.string.editor_error_body_invalid
    EditorError.CONTENT_INVALID -> R.string.editor_error_content_invalid
    EditorError.INVALID_DATE -> R.string.editor_error_date
    EditorError.INVALID_TIME -> R.string.editor_error_time
    EditorError.MISSING -> R.string.editor_error_missing
    EditorError.LOAD_FAILED -> R.string.editor_error_loading
    EditorError.SAVE_FAILED -> R.string.editor_error_save
    EditorError.STALE_REVISION -> R.string.editor_error_stale
}
