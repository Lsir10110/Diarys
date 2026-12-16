package dev.localdiary.app.feature.drafts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.DraftSummary
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DraftsRoute(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    onBack: () -> Unit,
    onOpenDraft: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DraftsViewModel = viewModel(factory = DraftsViewModel.factory(repository))
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    DraftsScreen(
        state = state,
        zone = clockProvider.zone(),
        onBack = onBack,
        onOpenDraft = onOpenDraft,
        onRetry = viewModel::refresh,
        modifier = modifier,
    )
}

@Composable
fun DraftsScreen(
    state: DraftsUiState,
    zone: ZoneId,
    onBack: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        DiaryTopBar(
            title = stringResource(R.string.drafts_title),
            onBack = onBack,
        )
        when {
            state.loading -> {
                DraftsCenteredMessage {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.drafts_loading),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                }
            }
            state.error -> {
                DraftsCenteredMessage {
                    Text(
                        text = stringResource(R.string.drafts_error),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onRetry,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(InkRadius.base),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                        elevation = null,
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = InkType.buttonPrimary,
                        )
                    }
                }
            }
            state.drafts.isEmpty() -> {
                DraftsCenteredMessage {
                    Text(
                        text = stringResource(R.string.drafts_empty_title),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.drafts_empty_caption),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                }
            }
            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(
                        items = state.drafts,
                        key = { it.id },
                    ) { draft ->
                        DraftRow(
                            draft = draft,
                            zone = zone,
                            onClick = { onOpenDraft(draft.id) },
                        )
                        HorizontalDivider(color = colors.edge)
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftsCenteredMessage(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 23.dp, vertical = 64.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
private fun DraftRow(
    draft: DraftSummary,
    zone: ZoneId,
    onClick: () -> Unit,
) {
    val colors = Ink.colors
    val diaryTime = "${DiaryDates.formatDate(draft.diaryDate)} ${DiaryDates.formatMinute(draft.minute)}"
    val savedAt = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
        .format(Instant.ofEpochMilli(draft.updatedMs).atZone(zone))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 23.dp, vertical = 16.dp),
    ) {
        Text(
            text = EntryRules.displayTitle(draft.title, draft.preview),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (draft.preview.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = draft.preview,
                style = InkType.emptyBody,
                color = colors.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = diaryTime,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.drafts_saved_at, savedAt),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
        }
    }
}
