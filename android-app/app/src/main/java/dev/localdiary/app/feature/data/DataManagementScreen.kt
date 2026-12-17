package dev.localdiary.app.feature.data

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.backup.BackupFailure
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.BackupSummary
import dev.localdiary.app.data.backup.TxtFailure
import dev.localdiary.app.data.backup.TxtManager
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DataManagementRoute(
    backupManager: BackupManager,
    txtManager: TxtManager,
    clockProvider: ClockProvider,
    onBack: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onRestoreSuccess: (BackupSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DataManagementViewModel = viewModel(
        factory = DataManagementViewModel.factory(backupManager, txtManager, clockProvider),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exportBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? -> uri?.let(viewModel::exportBackup) }
    val checkBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> uri?.let(viewModel::checkBackup) }
    val importTxt = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> uri?.let(viewModel::importTxt) }
    val restoreBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> uri?.let(viewModel::restoreBackup) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    BackHandler(enabled = state.job != null || state.restorePreview != null) {
        if (state.restorePreview != null) viewModel.respondRestorePreview(false) else viewModel.cancel()
    }
    LaunchedEffect(state.draftToOpen) {
        val id = state.draftToOpen ?: return@LaunchedEffect
        viewModel.consumeDraftToOpen()
        onOpenDraft(id)
    }
    LaunchedEffect(state.restoreCompleted) {
        val summary = state.restoreCompleted ?: return@LaunchedEffect
        viewModel.consumeRestoreCompleted()
        onRestoreSuccess(summary)
    }

    DataManagementScreen(
        state = state,
        clockProvider = clockProvider,
        onBack = {
            when {
                state.restorePreview != null -> viewModel.respondRestorePreview(false)
                state.job != null -> viewModel.cancel()
                else -> onBack()
            }
        },
        onExportBackup = { exportBackup.launch(viewModel.defaultBackupName()) },
        onCheckBackup = { checkBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
        onImportTxt = { importTxt.launch(arrayOf("text/plain", "text/*", "application/octet-stream")) },
        onRestoreBackup = { restoreBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
        onConfirmRestore = { viewModel.respondRestorePreview(true) },
        onCancelRestore = { viewModel.respondRestorePreview(false) },
        onCancel = viewModel::cancel,
        onDismissOutcome = viewModel::dismissOutcome,
        modifier = modifier,
    )
}

@Composable
fun DataManagementScreen(
    state: DataManagementUiState,
    clockProvider: ClockProvider,
    onBack: () -> Unit,
    onExportBackup: () -> Unit,
    onCheckBackup: () -> Unit,
    onImportTxt: () -> Unit,
    onRestoreBackup: () -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
    onCancel: () -> Unit,
    onDismissOutcome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val context = LocalContext.current
    val padding = InkDimens.pagePadding()
    val zone = remember { clockProvider.zone() }
    val active = state.job != null
    val dateTime = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            .testTag("data_management"),
    ) {
        DiaryTopBar(
            title = stringResource(R.string.data_title),
            onBack = onBack,
            backEnabled = state.job?.cancelRequested != true,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = padding),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.data_local_heading),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(InkRadius.base),
                color = colors.panel,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    state.usage?.let { usage ->
                        Text(
                            stringResource(
                                R.string.data_usage,
                                Formatter.formatShortFileSize(context, usage.databaseBytes),
                                Formatter.formatShortFileSize(context, usage.assetBytes),
                                usage.assetCount,
                            ),
                            style = InkType.emptyBody,
                            color = colors.ink,
                        )
                        if (usage.nearLimit) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.data_near_limit),
                                style = InkType.chip,
                                color = colors.accent,
                            )
                        }
                    } ?: Text(
                        stringResource(R.string.data_usage_loading),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.data_scope_note),
                        style = InkType.chip,
                        color = colors.muted,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.lastVerifiedMs?.let { ms ->
                            stringResource(
                                R.string.data_last_verified,
                                dateTime.format(Instant.ofEpochMilli(ms).atZone(zone)),
                            )
                        } ?: stringResource(R.string.data_never_verified),
                        style = InkType.chip,
                        color = colors.muted,
                    )
                }
            }

            Spacer(Modifier.height(26.dp))
            Text(
                stringResource(R.string.data_backup_heading),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.data_backup_explain),
                style = InkType.emptyBody,
                color = colors.muted,
            )
            Spacer(Modifier.height(14.dp))
            DataActionButton(
                text = stringResource(R.string.data_export_backup),
                primary = true,
                enabled = !active,
                onClick = onExportBackup,
                testTag = "data_export_backup",
            )
            Spacer(Modifier.height(10.dp))
            DataActionButton(
                text = stringResource(R.string.data_check_backup),
                primary = false,
                enabled = !active,
                onClick = onCheckBackup,
                testTag = "data_check_backup",
            )

            Spacer(Modifier.height(26.dp))
            Text(
                stringResource(R.string.data_restore_heading),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.data_restore_explain),
                style = InkType.emptyBody,
                color = colors.muted,
            )
            Spacer(Modifier.height(14.dp))
            DataActionButton(
                text = stringResource(R.string.data_restore_backup),
                primary = false,
                enabled = !active,
                onClick = onRestoreBackup,
                testTag = "data_restore_backup",
            )

            Spacer(Modifier.height(26.dp))
            Text(
                stringResource(R.string.data_txt_heading),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.data_txt_explain),
                style = InkType.emptyBody,
                color = colors.muted,
            )
            Spacer(Modifier.height(14.dp))
            DataActionButton(
                text = stringResource(R.string.data_import_txt),
                primary = false,
                enabled = !active,
                onClick = onImportTxt,
                testTag = "data_import_txt",
            )

            state.outcome?.let { outcome ->
                Spacer(Modifier.height(22.dp))
                Surface(
                    shape = RoundedCornerShape(InkRadius.base),
                    color = colors.panel,
                    modifier = Modifier.fillMaxWidth().testTag("data_outcome"),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            outcomeMessage(outcome),
                            style = InkType.emptyBody,
                            color = colors.ink,
                        )
                        TextButton(
                            onClick = onDismissOutcome,
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.data_dismiss), color = colors.primary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    state.job?.takeIf { state.restorePreview == null }?.let { job ->
        AlertDialog(
            onDismissRequest = {},
            containerColor = colors.background,
            title = {
                Text(jobPhaseLabel(job), style = InkType.sectionHeading, color = colors.ink)
            },
            text = {
                Column {
                    if (job.total > 0) {
                        val fraction = (job.done.toFloat() / job.total.toFloat()).coerceIn(0f, 1f)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(colors.edge)
                                .testTag("data_job_progress"),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction)
                                    .height(4.dp)
                                    .background(colors.primary),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(
                                R.string.data_progress,
                                Formatter.formatShortFileSize(context, job.done),
                                Formatter.formatShortFileSize(context, job.total),
                            ),
                            style = InkType.chip,
                            color = colors.muted,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.data_keep_foreground),
                        style = InkType.chip,
                        color = colors.muted,
                    )
                    if (job.kind == DataJobKind.RESTORE && !job.cancelAllowed) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.data_restore_do_not_close),
                            style = InkType.chip,
                            color = colors.accent,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onCancel,
                    enabled = job.cancelAllowed && !job.cancelRequested,
                ) {
                    Text(
                        stringResource(
                            if (job.cancelRequested) R.string.data_cancelling else R.string.data_cancel,
                        ),
                        color = if (job.cancelRequested || !job.cancelAllowed) colors.muted else colors.accent,
                    )
                }
            },
        )
    }

    state.restorePreview?.let { preview ->
        AlertDialog(
            onDismissRequest = onCancelRestore,
            containerColor = colors.background,
            modifier = Modifier.testTag("data_restore_preview"),
            title = {
                Text(
                    stringResource(R.string.data_restore_preview_title),
                    style = InkType.sectionHeading,
                    color = colors.ink,
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.data_restore_preview_summary,
                            dateTime.format(Instant.ofEpochMilli(preview.summary.exportedAtMs).atZone(zone)),
                            preview.summary.active,
                            preview.summary.trashed,
                            preview.summary.drafts,
                            preview.summary.images,
                            preview.summary.books,
                            Formatter.formatShortFileSize(context, preview.archiveBytes),
                        ),
                        style = InkType.emptyBody,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.data_restore_preview_note),
                        style = InkType.chip,
                        color = colors.muted,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmRestore,
                    modifier = Modifier.testTag("data_restore_confirm"),
                ) {
                    Text(stringResource(R.string.data_restore_confirm), color = colors.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelRestore) {
                    Text(stringResource(R.string.data_cancel), color = colors.muted)
                }
            },
        )
    }
}

@Composable
private fun DataActionButton(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = Ink.colors
    val modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = InkDimens.primaryButtonMinHeight)
        .testTag(testTag)
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(InkRadius.base),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            elevation = null,
        ) { Text(text, style = InkType.buttonPrimary) }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(InkRadius.base),
        ) { Text(text, style = InkType.buttonSecondary, color = colors.primary) }
    }
}

@Composable
private fun jobPhaseLabel(job: DataJob): String = stringResource(
    when (job.phase) {
        DataJobPhase.PREPARING -> R.string.data_phase_preparing
        DataJobPhase.WRITING -> R.string.data_phase_writing
        DataJobPhase.VERIFYING -> R.string.data_phase_verifying
        DataJobPhase.CHECKING -> R.string.data_phase_checking
        DataJobPhase.IMPORTING -> R.string.data_phase_importing
        DataJobPhase.RESTORING -> R.string.data_phase_restoring
        DataJobPhase.CANCELLING -> R.string.data_phase_cancelling
    },
)

@Composable
private fun outcomeMessage(outcome: DataOutcome): String = when (outcome) {
    is DataOutcome.ExportSuccess -> stringResource(
        R.string.data_export_success,
        outcome.summary.active,
        outcome.summary.trashed,
        outcome.summary.drafts,
        outcome.summary.images,
    )
    DataOutcome.ExportUnverified -> stringResource(R.string.data_export_unverified)
    is DataOutcome.ExportFailed -> {
        val base = stringResource(R.string.data_export_failed, failureText(outcome.reason))
        if (outcome.partialLeft) base + " " + stringResource(R.string.data_partial_left) else base
    }
    is DataOutcome.ExportCancelled -> if (outcome.partialLeft) {
        stringResource(R.string.data_cancelled_partial_left)
    } else {
        stringResource(R.string.data_cancelled_clean)
    }
    is DataOutcome.CheckSuccess -> stringResource(
        R.string.data_check_success,
        outcome.summary.active,
        outcome.summary.trashed,
        outcome.summary.drafts,
        outcome.summary.images,
    )
    is DataOutcome.CheckFailed -> stringResource(R.string.data_check_failed, failureText(outcome.reason))
    is DataOutcome.ImportFailed -> stringResource(R.string.data_import_failed, txtFailureText(outcome.reason))
    is DataOutcome.RestoreBlocked -> stringResource(
        R.string.data_restore_blocked,
        outcome.summary.active,
        outcome.summary.trashed,
        outcome.summary.drafts,
        outcome.summary.images,
        outcome.summary.books,
        restoreFailureText(outcome.reason),
    )
    is DataOutcome.RestoreFailed -> stringResource(
        R.string.data_restore_failed,
        restoreFailureText(outcome.reason),
    )
}

@Composable
private fun failureText(reason: BackupFailure): String = stringResource(
    when (reason) {
        BackupFailure.EDITOR_BUSY -> R.string.data_error_editor_busy
        BackupFailure.EDITOR_PENDING -> R.string.data_error_editor_pending
        BackupFailure.NOT_EMPTY -> R.string.data_error_not_empty
        BackupFailure.SPACE -> R.string.data_error_space
        BackupFailure.LIMIT -> R.string.data_error_limit
        BackupFailure.INVALID -> R.string.data_error_invalid
        BackupFailure.VERSION -> R.string.data_error_version
        BackupFailure.HASH -> R.string.data_error_hash
        BackupFailure.RELATION -> R.string.data_error_relation
        BackupFailure.IMAGE -> R.string.data_error_image
        BackupFailure.IO -> R.string.data_error_io
        BackupFailure.VERIFY_FAILED -> R.string.data_error_verify_failed
        BackupFailure.UNKNOWN -> R.string.data_error_unknown
    },
)

@Composable
private fun restoreFailureText(reason: BackupFailure): String = when (reason) {
    BackupFailure.NOT_EMPTY -> stringResource(R.string.data_error_not_empty)
    BackupFailure.EDITOR_BUSY -> stringResource(R.string.data_restore_error_editor_busy)
    else -> failureText(reason)
}

@Composable
private fun txtFailureText(failure: TxtFailure): String = stringResource(
    when (failure) {
        TxtFailure.TOO_LARGE -> R.string.data_txt_error_too_large
        TxtFailure.INVALID_ENCODING -> R.string.data_txt_error_encoding
        TxtFailure.EMPTY -> R.string.data_txt_error_empty
        TxtFailure.TOO_LONG -> R.string.data_txt_error_too_long
        TxtFailure.INVALID_CHARACTERS -> R.string.data_txt_error_characters
        TxtFailure.IO -> R.string.data_txt_error_io
        TxtFailure.STORAGE -> R.string.data_txt_error_storage
    },
)
