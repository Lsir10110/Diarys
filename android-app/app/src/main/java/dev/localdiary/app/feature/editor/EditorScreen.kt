package dev.localdiary.app.feature.editor

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
) {
    val viewModel: EditorViewModel = viewModel(
        key = "editor-${draftId ?: entryId ?: "new"}-${initialDate ?: ""}",
        factory = EditorViewModel.factory(
            repository = repository,
            clockProvider = clockProvider,
            entryId = entryId,
            draftId = draftId,
            initialDate = initialDate,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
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
    EditorScreen(
        state = state,
        clockProvider = clockProvider,
        titleState = viewModel.titleState,
        bodyState = viewModel.bodyState,
        titleInputTransformation = viewModel.titleInputTransformation,
        bodyInputTransformation = viewModel.bodyInputTransformation,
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
        modifier = modifier,
    )
}

@Composable
fun EditorScreen(
    state: EditorUiState,
    clockProvider: ClockProvider,
    titleState: TextFieldState,
    bodyState: TextFieldState,
    titleInputTransformation: InputTransformation,
    bodyInputTransformation: InputTransformation,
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
) {
    val colors = Ink.colors
    val focusManager = LocalFocusManager.current
    val isEditing = state.draftOf != null
    val loadFailedWithoutData = state.error == EditorError.LOAD_FAILED &&
        !state.loading &&
        state.draftId == null

    BackHandler {
        if (state.loading || state.missing || loadFailedWithoutData) {
            onBack()
        } else {
            onRequestExit()
        }
    }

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
            onBack = onRequestExit,
            backEnabled = !state.completing,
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
                        text = stringResource(R.string.editor_error_loading),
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
            else -> {
                EditorForm(
                    state = state,
                    clockProvider = clockProvider,
                    titleState = titleState,
                    bodyState = bodyState,
                    titleInputTransformation = titleInputTransformation,
                    bodyInputTransformation = bodyInputTransformation,
                    onDateChange = onDateChange,
                    onTimeChange = onTimeChange,
                    onComplete = onComplete,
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
    bodyState: TextFieldState,
    titleInputTransformation: InputTransformation,
    bodyInputTransformation: InputTransformation,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val focusManager = LocalFocusManager.current
    val horizontalPadding = 23.dp
    val inputEnabled = !state.completing && state.savedEntryId == null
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding),
        ) {
            Spacer(Modifier.height(4.dp))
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_count,
                        state.titleLength,
                        EntryRules.MAX_TITLE_LENGTH,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.sp,
                    ),
                    color = if (state.titleLength >= EntryRules.MAX_TITLE_LENGTH) {
                        colors.accent
                    } else {
                        colors.muted
                    },
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                color = colors.edge,
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp),
            ) {
                if (bodyState.text.isEmpty()) {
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
                        .heightIn(min = 220.dp)
                        .testTag("editor_body"),
                    textStyle = bodyStyle,
                    cursorBrush = SolidColor(colors.accent),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_count,
                        state.bodyLength,
                        EntryRules.MAX_BODY_LENGTH,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.sp,
                    ),
                    color = if (state.bodyLength >= EntryRules.MAX_BODY_LENGTH) {
                        colors.accent
                    } else {
                        colors.muted
                    },
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                color = colors.edge,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = state.dateText,
                    onValueChange = onDateChange,
                    enabled = inputEnabled,
                    modifier = Modifier.weight(1f).testTag("editor_date"),
                    label = { Text(stringResource(R.string.editor_date_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(InkRadius.base),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = editorFieldColors(),
                )
                OutlinedTextField(
                    value = state.timeText,
                    onValueChange = onTimeChange,
                    enabled = inputEnabled,
                    modifier = Modifier.weight(1f).testTag("editor_time"),
                    label = { Text(stringResource(R.string.editor_time_label)) },
                    placeholder = { Text(stringResource(R.string.editor_time_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(InkRadius.base),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = editorFieldColors(),
                )
            }
            val status = editorStatusText(state, clockProvider.zone())
            if (status != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.staleBase) colors.accent else colors.muted,
                )
            }
            val error = state.error
            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(error.messageRes()),
                    style = InkType.emptyBody,
                    color = colors.accent,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
        ) {
            Button(
                onClick = {
                    focusManager.clearFocus()
                    onComplete()
                },
                enabled = !state.completing && state.savedEntryId == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 49.dp),
                shape = RoundedCornerShape(InkRadius.base),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.primary.copy(alpha = 0.35f),
                    disabledContentColor = colors.onPrimary,
                ),
                elevation = null,
            ) {
                if (state.completing || state.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colors.onPrimary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = stringResource(
                        if (state.completing) R.string.editor_completing else R.string.editor_complete,
                    ),
                    style = InkType.buttonPrimary,
                )
            }
        }
    }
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
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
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
