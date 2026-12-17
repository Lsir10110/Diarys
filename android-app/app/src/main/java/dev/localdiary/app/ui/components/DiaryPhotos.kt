package dev.localdiary.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import dev.localdiary.app.domain.model.ImagePlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.localdiary.app.R
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType

val LocalAssetStore = staticCompositionLocalOf<AssetStore> { error("Missing diary asset store") }

@Composable
fun DiaryThumbnail(hash: String) {
    Spacer(Modifier.width(12.dp))
    Photo(hash, 0, Modifier.size(58.dp), thumbnail = true)
}

@Composable
private fun Photo(
    hash: String,
    index: Int,
    modifier: Modifier,
    thumbnail: Boolean = false,
    preview: Boolean = false,
    onMissing: (Boolean) -> Unit = {},
) {
    val store = LocalAssetStore.current
    val window = LocalWindowInfo.current.containerSize
    val limit = when {
        preview -> maxOf(window.width, window.height)
        thumbnail -> with(LocalDensity.current) { 86.dp.roundToPx() }
        else -> window.width.coerceAtMost(960)
    }
    var bitmap by remember(hash, limit) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(hash, limit) { mutableStateOf(false) }
    val report by rememberUpdatedState(onMissing)
    LaunchedEffect(hash, limit, store) {
        bitmap = store.load(hash, limit, thumbnail)
        failed = bitmap == null
        report(failed)
    }
    val image = bitmap
    val shape = RoundedCornerShape(if (thumbnail) InkRadius.entryThumb else InkRadius.base)
    val size = if (thumbnail || preview) modifier else {
        val ratio = image?.let { it.width.toFloat() / it.height } ?: 1.8f
        modifier.aspectRatio(ratio.coerceIn(0.65f, 2.6f))
    }
    Box(size.clip(shape).background(Ink.colors.panel), contentAlignment = Alignment.Center) {
        if (image != null) {
            Image(image.asImageBitmap(), stringResource(R.string.photo_index, index + 1),
                Modifier.fillMaxSize().testTag("photo_loaded_$index"),
                contentScale = if (thumbnail) ContentScale.Crop else ContentScale.Fit)
        } else if (failed) {
            Text(stringResource(R.string.photo_missing), style = InkType.chip, color = Ink.colors.accent)
        }
    }
}

@Composable
fun DiaryPhotos(
    images: List<String>,
    caption: (Int) -> String,
    textBlock: @Composable (Int) -> Unit,
    onCaption: ((Int, String) -> Unit)? = null,
    editable: Boolean = false,
    enabled: Boolean = true,
    onMove: (Int, Int) -> Unit = { _, _ -> },
    onRemove: (Int) -> Unit = {},
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(emptySet<String>()) }
    val colors = Ink.colors
    for (i in 0..images.size) {
        textBlock(i)
        if (i == images.size) break
        val hash = images[i]
        key(hash) {
            Spacer(Modifier.height(8.dp))
            Photo(hash, i, Modifier.fillMaxWidth().testTag("photo_$i").clickable(enabled = enabled) {
                selected = hash
            }, onMissing = { missing = if (it) missing + hash else missing - hash })
            val label = caption(i)
            if (editable || label.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .clickable(enabled = enabled && editable) { editing = hash }
                    .testTag("photo_caption_$i"), contentAlignment = Alignment.Center) {
                    Text(label.ifEmpty { stringResource(R.string.photo_caption) }, style = InkType.chip,
                        color = colors.muted, modifier = Modifier.padding(vertical = 6.dp))
                }
            } else Spacer(Modifier.height(12.dp))
        }
    }
    val editIndex = images.indexOf(editing)
    if (editIndex >= 0 && onCaption != null) {
        var value by rememberSaveable(editing) { mutableStateOf(caption(editIndex)) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.photo_caption)) },
            text = {
                OutlinedTextField(value, { if (it.length <= ImagePlacement.MAX_CAPTION) value = it },
                    singleLine = true, modifier = Modifier.testTag("caption_input"))
            },
            confirmButton = {
                TextButton(onClick = { editing = null; onCaption(editIndex, value.trim()) },
                    modifier = Modifier.testTag("caption_save")) { Text(stringResource(R.string.editor_complete)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_back)) }
            },
        )
    }
    val missingCount = images.count(missing::contains)
    if (missingCount > 0) {
        Text(stringResource(R.string.photos_lost, missingCount), Modifier.padding(top = 8.dp),
            style = InkType.chip, color = colors.accent)
    }
    val index = images.indexOf(selected)
    if (index < 0) return
    Dialog(onDismissRequest = { selected = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(colors.background).systemBarsPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.action_back)) }
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.photos_position, index + 1, images.size), style = InkType.chip, color = colors.muted)
                Spacer(Modifier.weight(1f))
                if (editable) {
                    TextButton(enabled = enabled, onClick = { selected = null; onRemove(index) }) {
                        Text(stringResource(R.string.photo_remove), color = colors.accent)
                    }
                } else Spacer(Modifier.width(64.dp))
            }
            Photo(images[index], index, Modifier.fillMaxWidth().weight(1f), preview = true)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = enabled && index > 0, onClick = { selected = images[index - 1] }) {
                    Text(stringResource(R.string.photo_previous))
                }
                if (editable) {
                    TextButton(enabled = enabled && index > 0, onClick = { onMove(index, index - 1) }) {
                        Text(stringResource(R.string.photo_earlier))
                    }
                    TextButton(enabled = enabled && index < images.lastIndex, onClick = { onMove(index, index + 1) }) {
                        Text(stringResource(R.string.photo_later))
                    }
                }
                TextButton(enabled = enabled && index < images.lastIndex, onClick = { selected = images[index + 1] }) {
                    Text(stringResource(R.string.photo_next))
                }
            }
        }
    }
}
