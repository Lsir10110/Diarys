package dev.localdiary.app.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import dev.localdiary.app.domain.model.EntryQuery
import dev.localdiary.app.feature.timeline.*
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.MetadataRules
import dev.localdiary.app.feature.editor.editorFieldColors
import dev.localdiary.app.ui.components.DiaryTopBar
import kotlinx.coroutines.CancellationException

@Composable
fun SearchRoute(repository: DiaryRepository, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink.colors.background).systemBarsPadding().imePadding()) {
        DiaryTopBar(stringResource(R.string.search), onBack = onBack)
        ResultsRoute(repository, favorites = false, onOpen = onOpen)
    }
}

@Composable
internal fun FavoritesRoute(repository: DiaryRepository, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink.colors.background).systemBarsPadding()) {
        DiaryTopBar(stringResource(R.string.favorites), onBack = onBack)
        ResultsRoute(repository, favorites = true, onOpen = onOpen, showFavoritesHeading = false)
    }
}

@Composable
internal fun ResultsRoute(
    repository: DiaryRepository,
    favorites: Boolean,
    onOpen: (String) -> Unit,
    showFavoritesHeading: Boolean = true,
) {
    val vm: TimelineViewModel = viewModel(key = if (favorites) "favorites" else "search",
        factory = TimelineViewModel.factory(repository, EntryQuery(favorite = favorites)))
    val current by vm.query.collectAsStateWithLifecycle()
    val query = requireNotNull(current)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    Column(Modifier.fillMaxSize()) {
        if (favorites && showFavoritesHeading) {
            Text(stringResource(R.string.favorites), Modifier.padding(InkDimens.pagePadding()),
                style = InkType.wordmark, color = Ink.colors.ink)
        } else {
            SearchControls(repository, query, vm::filter)
        }
        if (!MetadataRules.validLine(query.text.trim(), MetadataRules.MAX_QUERY)) {
            Text(stringResource(R.string.search_error), Modifier.padding(horizontal = InkDimens.pagePadding()),
                color = Ink.colors.accent, style = InkType.emptyBody)
        } else {
            ReviewList(vm, onOpen, empty = {
                Text(stringResource(if (favorites) R.string.no_favorites else R.string.no_results),
                    color = Ink.colors.muted, style = InkType.emptyBody)
                if (!favorites && query != EntryQuery()) {
                    TextButton({ vm.filter(EntryQuery()) }) { Text(stringResource(R.string.search_clear)) }
                }
            })
        }
    }
}

private enum class Filter(val label: Int) {
    MOOD(R.string.mood), TAG(R.string.tags), PLACE(R.string.place)
}

@Composable
private fun SearchControls(repository: DiaryRepository, query: EntryQuery, change: (EntryQuery) -> Unit) {
    val focus = LocalFocusManager.current
    var dialog by rememberSaveable { mutableStateOf<Filter?>(null) }
    val padding = InkDimens.pagePadding()
    OutlinedTextField(
        value = query.text, onValueChange = { change(query.copy(text = it)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = padding).testTag("search_input"),
        colors = editorFieldColors(), shape = CircleShape,
        placeholder = { Text(stringResource(R.string.search_hint), style = InkType.chip) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(19.dp)) },
    )
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = padding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun Chip(text: String, active: Boolean, click: () -> Unit) {
            Surface(onClick = { focus.clearFocus(); click() }, shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 6.dp),
                color = if (active) Ink.colors.primary else Ink.colors.panel) {
                Text(text, modifier = Modifier.widthIn(max = 142.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = InkType.chip,
                    color = if (active) Ink.colors.onPrimary else Ink.colors.ink)
            }
        }
        Chip(stringResource(R.string.favorites), query.favorite) { change(query.copy(favorite = !query.favorite)) }
        Chip(EntryRules.moodLabel(query.mood) ?: stringResource(R.string.mood), query.mood != null) { dialog = Filter.MOOD }
        Chip(query.tag?.let { "#$it" } ?: stringResource(R.string.tags), query.tag != null) { dialog = Filter.TAG }
        Chip(query.place ?: stringResource(R.string.place), query.place != null) { dialog = Filter.PLACE }
        if (query != EntryQuery()) {
            TextButton({ change(EntryQuery()) }) { Text(stringResource(R.string.search_clear), style = InkType.chip) }
        }
    }
    dialog?.let { filter ->
        FilterPicker(repository, filter, close = { dialog = null }) { value ->
            change(when (filter) {
                Filter.MOOD -> query.copy(mood = value)
                Filter.TAG -> query.copy(tag = value)
                Filter.PLACE -> query.copy(place = value)
            })
            dialog = null
        }
    }
}

@Composable
private fun FilterPicker(repository: DiaryRepository, filter: Filter, close: () -> Unit, select: (String?) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(filter, attempt) {
        failed = false
        try {
            choices = when (filter) {
                Filter.MOOD -> MetadataRules.moods
                Filter.TAG -> repository.activeTags()
                Filter.PLACE -> repository.places()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val label = stringResource(filter.label)
    AlertDialog(
        onDismissRequest = close, containerColor = Ink.colors.background,
        title = { Text(label, style = InkType.sectionHeading) },
        text = {
            when {
                failed -> TextButton({ attempt++ }) { Text(stringResource(R.string.action_retry)) }
                choices == null -> CircularProgressIndicator()
                choices.isNullOrEmpty() -> Text(stringResource(R.string.no_options, label))
                else -> LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(choices.orEmpty(), key = { it }) { item ->
                        Text(if (filter == Filter.MOOD) EntryRules.moodLabel(item).orEmpty() else item,
                            Modifier.fillMaxWidth().clickable { select(item) }.padding(vertical = 15.dp),
                            style = InkType.buttonSecondary, color = Ink.colors.primary)
                    }
                }
            }
        },
        confirmButton = { TextButton({ select(null) }) { Text(stringResource(R.string.clear_value)) } },
        dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
    )
}
