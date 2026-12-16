package dev.localdiary.app.feature.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import dev.localdiary.app.domain.model.PurgePlan
import dev.localdiary.app.domain.model.TrashItem
import dev.localdiary.app.feature.detail.EntryBody
import dev.localdiary.app.ui.components.DiaryThumbnail
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TrashRoute(repository: DiaryRepository, clock: ClockProvider, onBack: () -> Unit) {
    val vm = viewModel { TrashViewModel(repository) }
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    val preview = state.preview
    val selected = preview?.let { entry -> state.rows.find { it.id == entry.id } }
    val list = rememberLazyListState()
    val deletedTime = remember(clock.zone()) {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(clock.zone())
    }
    val back = { if (preview != null) vm.closePreview() else onBack() }
    BackHandler(state.busy || preview != null) { if (!state.busy) back() }
    val padding = InkDimens.pagePadding()
    Column(Modifier.fillMaxSize().background(Ink.colors.background).systemBarsPadding()) {
        DiaryTopBar(stringResource(R.string.trash_title), onBack = back, backEnabled = !state.busy,
            actions = {
                if (selected == null && state.rows.isNotEmpty() && !state.failed) {
                    TextButton({ vm.requestPurge(null) }, enabled = !state.busy) {
                        Text(stringResource(R.string.trash_empty_action), color = Ink.colors.accent)
                    }
                }
            })
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink.colors.primary)
        state.notice?.let {
            Text(stringResource(it), Modifier.fillMaxWidth().background(Ink.colors.panel)
                .padding(horizontal = padding, vertical = 12.dp), style = InkType.emptyBody,
                color = if (it == R.string.trash_failed) Ink.colors.accent else Ink.colors.primary)
        }
        when {
            state.failed -> {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.trash_load_error), color = Ink.colors.ink)
                    TextButton(vm::refresh) { Text(stringResource(R.string.action_retry)) }
                }
            }
            preview != null && selected != null -> {
                EntryBody(preview, Modifier.weight(1f))
                HorizontalDivider(color = Ink.colors.edge)
                Actions(selected, vm, !state.busy, Modifier.padding(horizontal = padding, vertical = 8.dp))
            }
            state.rows.isEmpty() && !state.busy -> {
                Column(Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_trash), null, Modifier.size(36.dp), tint = Ink.colors.muted)
                    Spacer(Modifier.height(18.dp))
                    Text(stringResource(R.string.trash_empty), style = InkType.sectionHeading, color = Ink.colors.ink)
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.trash_hint), style = InkType.emptyBody, color = Ink.colors.muted)
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize().testTag("trash_list"), state = list,
                contentPadding = PaddingValues(horizontal = padding, vertical = 12.dp)) {
                item {
                    Text(stringResource(R.string.trash_hint), Modifier.padding(bottom = 16.dp),
                        style = InkType.emptyBody, color = Ink.colors.muted)
                }
                items(state.rows, key = { it.id }) { item ->
                    HorizontalDivider(color = Ink.colors.edge)
                    Row(Modifier.fillMaxWidth().clickable(enabled = !state.busy) { vm.open(item) }
                        .padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(item.date + "   " + DiaryDates.formatMinute(item.minute),
                                style = InkType.chip, color = Ink.colors.primary)
                            Text(EntryRules.displayTitle(item.title, item.preview), maxLines = 2,
                                overflow = TextOverflow.Ellipsis, style = InkType.sectionHeading, color = Ink.colors.ink)
                            Text(stringResource(R.string.trash_deleted_at,
                                deletedTime.format(Instant.ofEpochMilli(item.deletedMs))),
                                style = InkType.chip, color = Ink.colors.muted)
                        }
                        if (item.favorite) Icon(painterResource(R.drawable.ic_heart_filled),
                            stringResource(R.string.timeline_favorite), Modifier.size(16.dp), tint = Ink.colors.accent)
                        item.thumb?.let { DiaryThumbnail(it) }
                    }
                    Actions(item, vm, !state.busy, Modifier.padding(bottom = 6.dp))
                }
                if (state.more) item {
                    TextButton(vm::more, Modifier.fillMaxWidth(), enabled = !state.busy) {
                        Text(stringResource(R.string.trash_more))
                    }
                }
            }
        }
    }
    state.plan?.let { PurgeDialog(it, selected ?: state.rows.find { row -> row.id == it.sourceId },
        vm::cancelPurge, vm::confirmPurge) }
}

@Composable
private fun Actions(item: TrashItem, vm: TrashViewModel, enabled: Boolean, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ vm.requestPurge(item) }, enabled = enabled) {
            Text(stringResource(R.string.trash_purge), color = Ink.colors.accent)
        }
        TextButton({ vm.restore(item) }, enabled = enabled) {
            Text(stringResource(R.string.trash_restore), color = Ink.colors.primary)
        }
    }
}

@Composable
private fun PurgeDialog(plan: PurgePlan, item: TrashItem?, cancel: () -> Unit, confirm: () -> Unit) {
    var finalStep by remember(plan) { mutableStateOf(false) }
    var showShelf by remember(plan) { mutableStateOf(false) }
    val title = when {
        showShelf -> R.string.trash_shelf
        finalStep -> R.string.trash_final
        plan.sourceId == null -> R.string.trash_empty_ask
        else -> R.string.trash_purge_ask
    }
    AlertDialog(
        onDismissRequest = { if (showShelf) showShelf = false else cancel() },
        containerColor = Ink.colors.background,
        title = { Text(stringResource(title), style = InkType.sectionHeading) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!showShelf) item {
                    Text(if (item == null) stringResource(R.string.trash_all_count, plan.versions.size)
                        else item.date + "  ·  " + EntryRules.displayTitle(item.title, item.preview),
                        style = InkType.buttonPrimary, color = Ink.colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                item {
                    Text(if (plan.books.isEmpty()) stringResource(R.string.trash_no_copies)
                        else stringResource(R.string.trash_copies, plan.books.size),
                        style = InkType.emptyBody, color = Ink.colors.primary)
                }
                items(plan.books, key = { it.id }) { book ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_book), null, Modifier.size(18.dp), tint = Ink.colors.muted)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(book.title, style = InkType.emptyBody, color = Ink.colors.ink)
                            if (showShelf) {
                                val location = if (book.copies == 1) stringResource(R.string.trash_chapter, book.firstChapter)
                                    else stringResource(R.string.trash_chapters, book.copies, book.firstChapter)
                                Text(location, style = InkType.chip, color = Ink.colors.muted)
                            }
                        }
                    }
                }
                if (!showShelf) item {
                    Text(stringResource(R.string.trash_irreversible), color = Ink.colors.accent, style = InkType.emptyBody)
                    if (plan.books.isNotEmpty()) {
                        TextButton({ showShelf = true }) {
                            Icon(painterResource(R.drawable.ic_shelf), null, Modifier.size(18.dp))
                            Text(stringResource(R.string.trash_view_books))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (showShelf) {
                TextButton({ showShelf = false }) { Text(stringResource(R.string.action_back)) }
            } else {
                TextButton({ if (finalStep) confirm() else finalStep = true }) {
                    Text(stringResource(if (finalStep) R.string.trash_confirm else R.string.trash_continue),
                        color = Ink.colors.accent)
                }
            }
        },
        dismissButton = {
            if (!showShelf) TextButton(cancel) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
