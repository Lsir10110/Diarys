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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

@Composable
fun EditorRoute(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    entryId: String?,
    initialDate: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: EditorViewModel = viewModel(
        key = "editor-${entryId ?: "new"}-${initialDate ?: ""}",
        factory = EditorViewModel.factory(
            repository = repository,
            clockProvider = clockProvider,
            entryId = entryId,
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
    EditorScreen(
        state = state,
        onTitleChange = viewModel::onTitleChange,
        onBodyChange = viewModel::onBodyChange,
        onDateChange = viewModel::onDateChange,
        onTimeChange = viewModel::onTimeChange,
        onSave = viewModel::save,
        onBack = onBack,
        onRetry = viewModel::retryLoad,
        modifier = modifier,
    )
}

@Composable
fun EditorScreen(
    state: EditorUiState,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
) {
    val colors = Ink.colors
    var showDiscardDialog by remember { mutableStateOf(false) }
    val isEditing = state.entryId != null
    val loadFailedWithoutData = state.error == EditorError.LOAD_FAILED &&
        state.expectedRevision == null &&
        state.entryId != null

    fun requestBack() {
        if (state.isDirty && !state.saving) {
            showDiscardDialog = true
        } else if (!state.saving) {
            onBack()
        }
    }

    BackHandler(enabled = state.saving || (state.isDirty && !state.saving)) {
        if (!state.saving) {
            showDiscardDialog = true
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
            onBack = ::requestBack,
            backEnabled = !state.saving,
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
                    onTitleChange = onTitleChange,
                    onBodyChange = onBodyChange,
                    onDateChange = onDateChange,
                    onTimeChange = onTimeChange,
                    onSave = onSave,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = colors.background,
            title = {
                Text(
                    text = stringResource(R.string.editor_discard_title),
                    style = InkType.sectionHeading,
                    color = colors.ink,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.editor_discard_caption),
                    style = InkType.emptyBody,
                    color = colors.muted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.editor_discard_confirm),
                        color = colors.accent,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(
                        text = stringResource(R.string.editor_discard_cancel),
                        color = colors.primary,
                    )
                }
            },
        )
    }
}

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
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val horizontalPadding = 23.dp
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
            BasicTextField(
                value = state.title,
                onValueChange = onTitleChange,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = titleStyle,
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    ) {
                        if (state.title.isEmpty()) {
                            Text(
                                text = stringResource(R.string.editor_title_placeholder),
                                style = titleStyle.copy(color = colors.muted),
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_count,
                        state.title.length,
                        EntryRules.MAX_TITLE_LENGTH,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.sp,
                    ),
                    color = colors.muted,
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                color = colors.edge,
            )
            Spacer(Modifier.height(14.dp))
            BasicTextField(
                value = state.body,
                onValueChange = onBodyChange,
                enabled = !state.saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp),
                textStyle = bodyStyle,
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp),
                    ) {
                        if (state.body.isEmpty()) {
                            Text(
                                text = stringResource(R.string.editor_body_placeholder),
                                style = bodyStyle.copy(color = colors.muted),
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_count,
                        state.body.length,
                        EntryRules.MAX_BODY_LENGTH,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.sp,
                    ),
                    color = colors.muted,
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
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.editor_date_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(InkRadius.base),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = editorFieldColors(),
                )
                OutlinedTextField(
                    value = state.timeText,
                    onValueChange = onTimeChange,
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.editor_time_label)) },
                    placeholder = { Text(stringResource(R.string.editor_time_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(InkRadius.base),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors = editorFieldColors(),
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
                onClick = onSave,
                enabled = !state.saving,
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
                if (state.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colors.onPrimary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = stringResource(
                        if (state.saving) R.string.editor_saving else R.string.editor_save,
                    ),
                    style = InkType.buttonPrimary,
                )
            }
        }
    }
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
