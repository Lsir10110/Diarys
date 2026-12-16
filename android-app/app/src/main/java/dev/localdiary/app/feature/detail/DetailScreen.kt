package dev.localdiary.app.feature.detail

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.components.DiaryPhotos
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType

@Composable
fun DetailRoute(
    repository: DiaryRepository,
    entryId: String,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-$entryId",
        factory = DetailViewModel.factory(repository, entryId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    DetailScreen(
        state = state,
        onBack = onBack,
        onEdit = onEdit,
        onRetry = { viewModel.refresh() },
        onFavorite = viewModel::toggleFavorite,
        modifier = modifier,
    )
}

@Composable
fun DetailScreen(
    state: DetailUiState,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onFavorite: () -> Unit = {},
) {
    val colors = Ink.colors
    val entry = state.entry
    val toolbarTitle = if (entry != null) {
        stringResource(
            R.string.detail_toolbar_title,
            entry.diaryDate.monthValue,
            entry.diaryDate.dayOfMonth,
        )
    } else {
        stringResource(R.string.detail_default_title)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        DiaryTopBar(
            title = toolbarTitle,
            onBack = onBack,
            actions = {
                if (entry != null && !state.error) {
                    IconButton(onClick = onFavorite, enabled = !state.savingFavorite) {
                        Icon(
                            painterResource(if (entry.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart),
                            stringResource(if (entry.favorite) R.string.unfavorite else R.string.favorite),
                            Modifier.size(22.dp),
                            tint = if (entry.favorite) colors.accent else colors.primary,
                        )
                    }
                }
            },
        )
        if (state.favoriteError) {
            Text(stringResource(R.string.favorite_failed), Modifier.padding(horizontal = 22.dp),
                style = InkType.chip, color = colors.accent)
        }
        when {
            state.error -> {
                DetailMessage(
                    title = stringResource(R.string.detail_error),
                    caption = null,
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = onRetry,
                    modifier = Modifier.weight(1f),
                )
            }
            state.missing -> {
                DetailMessage(
                    title = stringResource(R.string.detail_missing_title),
                    caption = stringResource(R.string.detail_missing_caption),
                    actionLabel = stringResource(R.string.action_back),
                    onAction = onBack,
                    modifier = Modifier.weight(1f),
                )
            }
            state.loading && entry == null -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.detail_loading),
                        style = InkType.emptyBody,
                        color = colors.muted,
                    )
                }
            }
            entry != null -> {
                DetailContent(
                    state = state,
                    entry = entry,
                    onEdit = onEdit,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState,
    entry: dev.localdiary.app.domain.model.Entry,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val weekdayChars = stringResource(R.string.weekday_chars)
    val weekday = weekdayChars[entry.diaryDate.dayOfWeek.value - 1]
    val horizontalPadding = InkDimens.pagePadding()
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding),
        ) {
            Spacer(Modifier.height(8.dp))
            if (entry.title.trim().isNotEmpty()) {
                Text(
                    text = entry.title.trim(),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 27.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.ink,
                )
                Spacer(Modifier.height(10.dp))
            }
            Text(
                text = stringResource(
                    R.string.detail_date,
                    entry.diaryDate.year,
                    entry.diaryDate.monthValue,
                    entry.diaryDate.dayOfMonth,
                    weekday,
                ),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                ),
                color = colors.muted,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = DiaryDates.formatMinute(entry.minute),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                    color = colors.muted,
                )
                EntryRules.moodLabel(entry.mood)?.let { mood ->
                    Text(
                        text = " · $mood",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                        ),
                        color = colors.muted,
                    )
                }
                entry.place?.trim()?.takeIf { it.isNotEmpty() }?.let { place ->
                    Text(
                        text = " · $place",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                        ),
                        color = colors.muted,
                    )
                }
            }
            if (entry.tags.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(entry.tags.joinToString("   ") { "#$it" }, style = InkType.chip, color = colors.primary)
            }
            Spacer(Modifier.height(22.dp))
            if (entry.body.isNotEmpty()) {
                Text(
                    text = entry.body,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 34.sp,
                    ),
                    color = colors.ink,
                )
            }
            DiaryPhotos(entry.images)
            if (!entry.favorite && entry.mood == null && entry.place == null) {
                Spacer(Modifier.height(24.dp))
            }
            Spacer(Modifier.height(24.dp))
            if (state.loading) {
                Text(
                    text = stringResource(R.string.detail_loading),
                    style = InkType.emptyBody,
                    color = colors.muted,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
        ) {
            Button(
                onClick = { onEdit(entry.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = InkDimens.primaryButtonMinHeight),
                shape = RoundedCornerShape(InkRadius.base),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
                elevation = null,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_pen),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.action_edit),
                    style = InkType.buttonPrimary,
                )
            }
        }
    }
}

@Composable
private fun DetailMessage(
    title: String,
    caption: String?,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = InkDimens.contentPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = InkType.sectionHeading,
            color = colors.ink,
        )
        if (caption != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = caption,
                style = InkType.emptyBody,
                color = colors.muted,
            )
        }
        Spacer(Modifier.height(16.dp))
        Surface(
            onClick = onAction,
            shape = RoundedCornerShape(InkRadius.base),
            color = colors.primary,
            contentColor = colors.onPrimary,
        ) {
            Text(
                text = actionLabel,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = InkType.buttonPrimary,
            )
        }
    }
}
