package dev.localdiary.app.feature.data

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.localdiary.app.R
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.backup.BackupFailure
import dev.localdiary.app.data.backup.BackupSummary
import dev.localdiary.app.data.backup.RestorePreview
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DataManagementRestoreScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val clock = object : ClockProvider {
        override fun now(): Instant = Instant.parse("2026-12-16T02:00:00Z")
        override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
    }
    private val summary = BackupSummary(
        active = 2,
        trashed = 1,
        drafts = 2,
        images = 3,
        books = 1,
        exportedAtMs = 1_797_274_800_000L,
    )
    private val preview = RestorePreview(summary, archiveBytes = 123_456L, previewId = "preview-1")

    private fun show(
        state: DataManagementUiState,
        onConfirm: () -> Unit = {},
        onCancel: () -> Unit = {},
    ) {
        compose.setContent {
            DiaryTheme {
                DataManagementScreen(
                    state = state,
                    clockProvider = clock,
                    onBack = {},
                    onExportBackup = {},
                    onCheckBackup = {},
                    onImportTxt = {},
                    onRestoreBackup = {},
                    onConfirmRestore = onConfirm,
                    onCancelRestore = onCancel,
                    onCancel = onCancel,
                    onDismissOutcome = {},
                )
            }
        }
    }

    @Test
    fun previewDialogShowsSummaryAndRoutesConfirmAndCancel() {
        var confirmed = 0
        var cancelled = 0
        show(
            state = DataManagementUiState(
                restorePreview = preview,
                job = DataJob(DataJobKind.RESTORE, DataJobPhase.CHECKING),
            ),
            onConfirm = { confirmed += 1 },
            onCancel = { cancelled += 1 },
        )

        compose.onNodeWithTag("data_restore_preview").assertIsDisplayed()
        compose.onNodeWithTag("data_restore_confirm").performClick()
        compose.runOnIdle { assertEquals(1, confirmed) }
        compose.onNodeWithText(compose.activity.getString(R.string.data_cancel)).performClick()
        compose.runOnIdle { assertEquals(1, cancelled) }
    }

    @Test
    fun restoringJobCannotBeCancelledAndShowsKeepForegroundWarning() {
        show(
            state = DataManagementUiState(
                job = DataJob(
                    kind = DataJobKind.RESTORE,
                    phase = DataJobPhase.RESTORING,
                    cancelAllowed = false,
                ),
            ),
        )

        compose.onNodeWithText(
            compose.activity.getString(R.string.data_restore_do_not_close),
        ).assertIsDisplayed()
        compose.onNodeWithText(
            compose.activity.getString(R.string.data_cancel),
        ).assertIsNotEnabled()
        assertEquals(0, compose.onAllNodesWithTag("data_restore_preview").fetchSemanticsNodes().size)
    }

    @Test
    fun blockedOutcomeExplainsNonEmptyTarget() {
        show(
            state = DataManagementUiState(
                outcome = DataOutcome.RestoreBlocked(
                    summary = summary,
                    archiveBytes = 123_456L,
                    reason = BackupFailure.NOT_EMPTY,
                ),
            ),
        )

        compose.onNodeWithTag("data_outcome").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(
            compose.activity.getString(R.string.data_error_not_empty),
            substring = true,
        ).assertIsDisplayed()
    }
}
