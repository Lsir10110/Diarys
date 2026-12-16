package dev.localdiary.app.feature.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.localdiary.app.R
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.MetadataRules
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkType

@Composable
internal fun MetadataTools(state: EditorUiState, enabled: Boolean, open: (String) -> Unit) {
    @Composable
    fun Tool(key: String, icon: Int, title: Int, active: Boolean) {
        IconButton({ open(key) }, Modifier.testTag("edit_$key"), enabled = enabled) {
            Icon(painterResource(icon), stringResource(title), Modifier.size(22.dp),
                tint = if (active) Ink.colors.accent else Ink.colors.primary)
        }
    }
    Tool("mood", R.drawable.ic_smile, R.string.mood, state.mood != null)
    Tool("place", R.drawable.ic_pin, R.string.place, state.place != null)
    Tool("tags", R.drawable.ic_tag, R.string.tags, state.tags.isNotEmpty())
}

@Composable
internal fun EntryMetadataDialog(
    key: String,
    state: EditorUiState,
    close: () -> Unit,
    apply: (String?, String?, List<String>) -> Unit,
) {
    val editingTags = key == "tags"
    var input by rememberSaveable { mutableStateOf(if (key == "place") state.place.orEmpty() else "") }
    var tags by rememberSaveable { mutableStateOf<List<String>>(state.tags.toList()) }
    var mood by rememberSaveable { mutableStateOf(state.mood) }
    val tag = MetadataRules.tag(input)
    val next = if (tag.isEmpty()) tags else MetadataRules.sortedTags(tags + tag)
    val place = MetadataRules.place(input)
    val valid = when (key) {
        "tags" -> MetadataRules.valid(null, null, next)
        "place" -> MetadataRules.valid(null, place, emptyList())
        else -> true
    }
    val title = when (key) {
        "mood" -> R.string.mood
        "tags" -> R.string.tags
        else -> R.string.place
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = Ink.colors.background,
        title = { Text(stringResource(title), style = InkType.sectionHeading) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (key == "mood") {
                    MetadataRules.moods.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { code ->
                                TextButton({ mood = code }, Modifier.weight(1f).testTag("mood_$code"),
                                    colors = ButtonDefaults.textButtonColors(
                                        containerColor = if (mood == code) Ink.colors.primary else Ink.colors.background,
                                        contentColor = if (mood == code) Ink.colors.onPrimary else Ink.colors.ink,
                                    )) { Text(EntryRules.moodLabel(code).orEmpty()) }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_$key"),
                        colors = editorFieldColors(), isError = !valid,
                        label = { Text(stringResource(if (editingTags) R.string.tag_hint else R.string.place_hint)) },
                    )
                    if (!valid) Text(stringResource(if (editingTags) R.string.tag_error else R.string.place_error),
                        color = Ink.colors.accent, style = InkType.emptyBody)
                    if (editingTags) {
                        TextButton({
                            tags = next
                            input = ""
                        }, enabled = valid && tag.isNotEmpty()) { Text(stringResource(R.string.add_tag)) }
                        tags.forEach { value ->
                            val label = stringResource(R.string.remove_tag, value)
                            TextButton({ tags = tags - value },
                                Modifier.semantics { contentDescription = label }) {
                                Text("#$value    ×", color = Ink.colors.primary)
                            }
                        }
                    }
                }
                TextButton({
                    input = ""
                    tags = emptyList()
                    mood = null
                }) { Text(stringResource(R.string.clear_value), color = Ink.colors.accent) }
            }
        },
        confirmButton = {
            TextButton({
                apply(if (key == "mood") mood else state.mood,
                    if (key == "place") place else state.place,
                    if (editingTags) next else state.tags)
            }, enabled = valid) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } },
    )
}
