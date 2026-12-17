package dev.localdiary.app.feature.detail

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import dev.localdiary.app.data.backup.TxtExportResult
import dev.localdiary.app.data.backup.TxtManager
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.localdiary.app.domain.model.TrashResult
import dev.localdiary.app.domain.model.Entry
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
    txtManager: TxtManager,
    entryId: String,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onAddToBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-$entryId",
        factory = DetailViewModel.factory(repository, entryId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    var pending by remember { mutableStateOf<Entry?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val body = state.entry?.body
        if (uri != null && body != null) {
            exporting = true
            scope.launch {
                val result = txtManager.export(uri, body)
                exporting = false
                val message = when (result) {
                    TxtExportResult.Success -> R.string.txt_export_success
                    TxtExportResult.Empty -> R.string.txt_export_empty
                    is TxtExportResult.Failed -> if (result.partialDeleteFailed) {
                        R.string.txt_export_failed_partial
                    } else {
                        R.string.txt_export_failed
                    }
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val result = state.moveResult
    BackHandler(state.moving) { }
    LaunchedEffect(result) {
        if (result == TrashResult.SUCCESS || result == TrashResult.CHANGED) {
            Toast.makeText(context, if (result == TrashResult.SUCCESS) R.string.trash_moved
                else R.string.detail_missing_title, Toast.LENGTH_SHORT).show()
            onBack()
        }
    }
    pending?.let { entry ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = Ink.colors.background,
            title = { Text(stringResource(R.string.trash_ask), style = InkType.sectionHeading) },
            text = { Text(stringResource(R.string.trash_explain), color = Ink.colors.muted) },
            confirmButton = {
                TextButton({
                    pending = null
                    viewModel.moveToTrash(entry.revision)
                }) { Text(stringResource(R.string.trash_accept), color = Ink.colors.accent) }
            },
            dismissButton = {
                TextButton({ pending = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    if (result == TrashResult.HAS_DRAFT || result == TrashResult.FAILED) {
        val blocked = result == TrashResult.HAS_DRAFT
        AlertDialog(
            onDismissRequest = viewModel::dismissMoveResult,
            containerColor = Ink.colors.background,
            title = { Text(stringResource(if (blocked) R.string.trash_has_draft else R.string.trash_failed)) },
            text = { Text(stringResource(if (blocked) R.string.trash_handle_draft else R.string.trash_retry)) },
            confirmButton = {
                TextButton({
                    viewModel.dismissMoveResult()
                    if (blocked) onEdit(entryId) else viewModel.refresh()
                }) { Text(stringResource(if (blocked) R.string.trash_open_draft else R.string.trash_reload)) }
            },
            dismissButton = {
                TextButton(viewModel::dismissMoveResult) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    DetailScreen(
        onTrash = { pending = it },
        state = state,
        onBack = onBack,
        onEdit = onEdit,
        onAddToBook = onAddToBook,
        onRetry = { viewModel.refresh() },
        onFavorite = viewModel::toggleFavorite,
        onExport = { exportLauncher.launch(txtManager.defaultEntryName()) },
        exporting = exporting,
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
    onExport: () -> Unit = {},
    exporting: Boolean = false,
    onAddToBook: () -> Unit = {},
    onTrash: (Entry) -> Unit,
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
            backEnabled = !state.moving,
            onBack = onBack,
            actions = {
                if (entry != null && !state.error) {
                    IconButton(onClick = onAddToBook, enabled = !state.moving) {
                        Icon(
                            painterResource(R.drawable.ic_book),
                            stringResource(R.string.book_create_add_title),
                            Modifier.size(22.dp),
                            tint = colors.primary,
                        )
                    }
                    TextButton(
                        onClick = onExport,
                        enabled = !exporting && entry.body.isNotEmpty() && !state.moving && !state.savingFavorite,
                    ) {
                        Text(
                            stringResource(if (exporting) R.string.txt_exporting else R.string.txt_export_action),
                            style = InkType.chip,
                            color = colors.primary,
                        )
                    }
                    IconButton(onClick = onFavorite, enabled = !state.savingFavorite && !state.moving) {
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
                    onTrash = onTrash,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState,
    entry: Entry,
    onTrash: (Entry) -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(modifier = modifier.fillMaxSize()) {
        EntryBody(entry, Modifier.weight(1f))
        if (entry.body.isEmpty()) {
            Text(
                stringResource(R.string.txt_export_empty),
                Modifier.padding(horizontal = InkDimens.pagePadding()),
                style = InkType.chip,
                color = colors.muted,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = InkDimens.pagePadding(), vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ onTrash(entry) }, enabled = !state.savingFavorite && !state.moving) {
                if (state.moving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_trash), stringResource(R.string.trash_move),
                    Modifier.size(22.dp), tint = colors.muted)
            }
            Button(
                onClick = { onEdit(entry.id) },
                enabled = !state.moving && !state.savingFavorite,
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
internal fun EntryBody(entry: Entry, modifier: Modifier = Modifier) {
    val colors = Ink.colors
    val weekdayChars = stringResource(R.string.weekday_chars)
    val weekday = weekdayChars[entry.diaryDate.dayOfWeek.value - 1]
    val horizontalPadding = InkDimens.pagePadding()
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = horizontalPadding)) {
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
        DiaryPhotos(entry.images, caption = { entry.placements.getOrNull(it)?.caption.orEmpty() },
            textBlock = { index ->
                val start = if (index == 0) 0 else entry.placements.getOrNull(index - 1)?.offset(entry.body) ?: entry.body.length
                val end = entry.placements.getOrNull(index)?.offset(entry.body) ?: entry.body.length
                if (end > start) {
                    Text(
                        text = entry.body.substring(start, end),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 34.sp),
                        color = colors.ink,
                    )
                }
            },
        )
        if (!entry.favorite && entry.mood == null && entry.place == null) {
            Spacer(Modifier.height(24.dp))
        }
        Spacer(Modifier.height(24.dp))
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
