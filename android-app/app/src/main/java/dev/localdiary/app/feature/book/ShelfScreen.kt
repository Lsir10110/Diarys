package dev.localdiary.app.feature.book

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType

/** Root-tab shelf: rendered inside DiaryRoots' already inset column. */
@Composable
fun ShelfTab(
    repository: DiaryRepository,
    onOpenBook: (String) -> Unit,
    onCreateBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: ShelfViewModel = viewModel(
        key = "shelf-root",
        factory = ShelfViewModel.factory(repository, null, related = false),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    ShelfContent(
        state = state,
        related = false,
        onRetry = vm::refresh,
        onOpenBook = onOpenBook,
        onCreateBook = onCreateBook,
        modifier = modifier,
    )
}

/** Full-screen related shelf reached from trash's purge dialog. */
@Composable
fun ShelfRoute(
    repository: DiaryRepository,
    sourceId: String?,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onCreateBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: ShelfViewModel = viewModel(
        key = "shelf-related-${sourceId ?: "all"}",
        factory = ShelfViewModel.factory(repository, sourceId, related = true),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    Column(
        modifier.fillMaxSize().background(Ink.colors.background).systemBarsPadding(),
    ) {
        DiaryTopBar(
            title = stringResource(R.string.book_related_title),
            onBack = onBack,
        )
        ShelfContent(
            state = state,
            related = true,
            onRetry = vm::refresh,
            onOpenBook = onOpenBook,
            onCreateBook = onCreateBook,
        )
    }
}

@Composable
private fun ShelfContent(
    state: ShelfUiState,
    related: Boolean,
    onRetry: () -> Unit,
    onOpenBook: (String) -> Unit,
    onCreateBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val padding = InkDimens.pagePadding()
    Column(modifier.fillMaxSize()) {
        if (!related) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = padding, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.book_shelf_tab),
                    style = InkType.wordmark,
                    color = colors.ink,
                )
                TextButton(
                    onClick = onCreateBook,
                    modifier = Modifier.heightIn(min = InkDimens.iconButton).testTag("shelf_create"),
                ) {
                    Icon(painterResource(R.drawable.ic_pen), null, Modifier.size(18.dp), tint = colors.primary)
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.book_create_new), style = InkType.buttonSecondary, color = colors.primary)
                }
            }
        }
        when {
            state.error -> {
                Column(
                    Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.book_load_error), color = colors.ink)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }
            state.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            }
            state.items.isEmpty() -> {
                Column(
                    Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_shelf),
                        null,
                        Modifier.size(36.dp),
                        tint = colors.muted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(if (related) R.string.book_related_empty else R.string.book_shelf_empty_title),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                    if (!related) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.book_shelf_empty_caption),
                            style = InkType.emptyBody,
                            color = colors.muted,
                        )
                        Spacer(Modifier.height(22.dp))
                        Button(
                            onClick = onCreateBook,
                            modifier = Modifier.heightIn(min = InkDimens.primaryButtonMinHeight).testTag("shelf_create_first"),
                        ) {
                            Text(stringResource(R.string.book_create_first), style = InkType.buttonPrimary)
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize().testTag("shelf_list"),
                    contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
                ) {
                    items(state.items, key = { it.summary.id }) { item ->
                        ShelfRow(item, onClick = { onOpenBook(item.summary.id) })
                        HorizontalDivider(color = colors.edge)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(item: ShelfItem, onClick: () -> Unit) {
    val colors = Ink.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
            .testTag("shelf_book_${item.summary.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(item.summary.title, item.summary.cover, Modifier.width(68.dp).height(96.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                item.summary.title,
                style = InkType.sectionHeading,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.book_count_summary, item.summary.chapterCount, item.summary.imageCount),
                style = InkType.chip,
                color = colors.muted,
            )
            item.related?.let { related ->
                Text(
                    if (related.copies == 1) {
                        stringResource(R.string.trash_chapter, related.firstChapter)
                    } else {
                        stringResource(R.string.trash_chapters, related.copies, related.firstChapter)
                    },
                    style = InkType.chip,
                    color = colors.primary,
                )
            }
        }
    }
}
