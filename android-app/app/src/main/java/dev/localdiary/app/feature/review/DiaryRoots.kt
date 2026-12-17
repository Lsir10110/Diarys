package dev.localdiary.app.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.feature.timeline.*
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType
import java.time.LocalDate
import java.time.YearMonth
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.feature.book.ShelfTab

private enum class Root(val icon: Int, val title: Int) {
    HOME(R.drawable.ic_home, R.string.detail_default_title),
    CALENDAR(R.drawable.ic_calendar, R.string.calendar),
    WRITE(R.drawable.ic_feather, R.string.editor_title_new),
    SHELF(R.drawable.ic_shelf, R.string.book_shelf_tab),
    ME(R.drawable.ic_me, R.string.my_diary),
}

@Composable
fun DiaryRoots(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    onOpenEntry: (String) -> Unit,
    onWrite: (LocalDate?) -> Unit,
    onSearch: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenTurnLab: () -> Unit,
    onOpenData: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenBook: (String) -> Unit,
    onCreateBook: () -> Unit,
    restoreMessage: String? = null,
    onRestoreMessageShown: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(Root.HOME) }
    val holder = rememberSaveableStateHolder()
    val home: TimelineViewModel = viewModel(factory = TimelineViewModel.factory(repository))
    val timeline by home.state.collectAsStateWithLifecycle()
    BackHandler(tab != Root.HOME) { tab = Root.HOME }
    Column(Modifier.fillMaxSize().background(Ink.colors.background).systemBarsPadding()) {
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(tab.name) {
                when (tab) {
                    Root.HOME -> {
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { home.refresh() }
                        TimelineScreen(
                            state = timeline, clockProvider = clockProvider,
                            onRetry = home::refresh, onLoadMore = home::loadMore,
                            onOpenEntry = onOpenEntry, onWrite = { onWrite(null) },
                            onSearch = onSearch, onFavorites = onOpenFavorites,
                            onOpenTrash = onOpenTrash,
                            onOpenDrafts = onOpenDrafts, onOpenTurnLab = onOpenTurnLab,
                            onRestore = onOpenData,
                            restoreMessage = restoreMessage,
                            onRestoreMessageShown = onRestoreMessageShown,
                        )
                    }
                    Root.CALENDAR -> CalendarRoute(repository, clockProvider, onOpenEntry, onWrite)
                    Root.SHELF -> ShelfTab(repository, onOpenBook = onOpenBook, onCreateBook = onCreateBook)
                    Root.ME -> PersonalPage(
                        onOpenDrafts, onOpenFavorites, onSearch, onOpenTrash, onOpenData,
                        onOpenSettings, onOpenPrivacy,
                    )
                    Root.WRITE -> Unit
                }
            }
        }
        if (tab != Root.HOME || timeline.items.isNotEmpty()) {
            HorizontalDivider(color = Ink.colors.edge)
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Root.entries.forEach { item ->
                    val active = tab == item
                    val color = if (active) Ink.colors.primary else Ink.colors.muted
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (item == Root.WRITE) {
                            Surface(onClick = { onWrite(null) }, shape = CircleShape, color = Ink.colors.accent,
                                modifier = Modifier.size(53.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(item.icon), stringResource(R.string.timeline_write_content_description),
                                        Modifier.size(24.dp), tint = Ink.colors.onAccent)
                                }
                            }
                        } else {
                            Column(Modifier.fillMaxWidth().semantics { selected = active }
                                .clickable { tab = item }.heightIn(min = 48.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(painterResource(item.icon), null, Modifier.size(22.dp), tint = color)
                                Spacer(Modifier.height(3.dp))
                                Text(stringResource(item.title), color = color, fontSize = 11.sp, lineHeight = 15.sp,
                                    letterSpacing = 1.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalPage(
    drafts: () -> Unit,
    favorites: () -> Unit,
    search: () -> Unit,
    trash: () -> Unit,
    data: () -> Unit,
    settings: () -> Unit,
    privacy: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(InkDimens.pagePadding())) {
        Text(stringResource(R.string.my_diary), style = InkType.wordmark, color = Ink.colors.ink)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.local_only), style = InkType.emptyBody, color = Ink.colors.muted)
        Spacer(Modifier.height(32.dp))
        @Composable
        fun Link(icon: Int, title: Int, action: () -> Unit) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = action,
            ).padding(vertical = 19.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Ink.colors.primary)
                Spacer(Modifier.width(15.dp))
                Text(stringResource(title), style = InkType.buttonPrimary, color = Ink.colors.ink)
            }
            HorizontalDivider(color = Ink.colors.edge)
        }
        Link(R.drawable.ic_pen, R.string.home_drafts, drafts)
        Link(R.drawable.ic_heart, R.string.favorites, favorites)
        Link(R.drawable.ic_search, R.string.search, search)
        Link(R.drawable.ic_trash, R.string.trash_title, trash)
        Link(R.drawable.ic_book, R.string.data_title, data)
        Link(R.drawable.ic_book, R.string.reader_settings_title, settings)
        Link(R.drawable.ic_heart, R.string.privacy_title, privacy)
    }
}

@Composable
internal fun ReviewList(
    vm: TimelineViewModel,
    onOpen: (String) -> Unit,
    empty: @Composable () -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val padding = InkDimens.pagePadding()
    LazyColumn(Modifier.fillMaxSize().testTag("review_list"), state = list,
        contentPadding = PaddingValues(bottom = 20.dp)) {
        if (header != null) item("header") { header() }
        when {
            state.error -> item { TimelineErrorPanel(vm::refresh, Modifier.fillMaxWidth()) }
            state.loading -> item { TimelineLoadingPanel(Modifier.fillMaxWidth()) }
            state.items.isEmpty() -> item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    empty()
                }
            }
            else -> {
                itemsIndexed(state.items, key = { _, entry -> entry.id }) { index, entry ->
                    Column(Modifier.padding(horizontal = padding)) {
                        val month = YearMonth.from(entry.diaryDate)
                        if (header == null && (index == 0 || YearMonth.from(state.items[index - 1].diaryDate) != month)) {
                            Text(stringResource(R.string.calendar_month, month.year, month.monthValue),
                                Modifier.padding(top = 18.dp), style = InkType.sectionHeading, color = Ink.colors.ink)
                        }
                        EntryRow(entry, onClick = { onOpen(entry.id) })
                        HorizontalDivider(color = Ink.colors.edge)
                    }
                }
                item("footer") { TimelineFooter(state, vm::loadMore) }
            }
        }
    }
}
