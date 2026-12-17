package dev.localdiary.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.localdiary.app.R
import dev.localdiary.app.data.reader.ReaderFontScale
import dev.localdiary.app.data.reader.ReaderPreferences
import dev.localdiary.app.data.reader.ReaderTurnSpeed
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import kotlinx.coroutines.launch

@Composable
fun ReaderSettingsRoute(
    preferences: ReaderPreferences,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale by preferences.fontScale.collectAsStateWithLifecycle(initialValue = ReaderFontScale.NORMAL)
    val turnSpeed by preferences.turnSpeed.collectAsStateWithLifecycle(initialValue = ReaderTurnSpeed.NORMAL)
    val reduceMotion by preferences.reduceMotion.collectAsStateWithLifecycle(initialValue = false)
    val resetNotice by preferences.preferencesReset.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    ReaderSettingsScreen(
        fontScale = fontScale,
        turnSpeed = turnSpeed,
        reduceMotion = reduceMotion,
        resetNotice = resetNotice,
        onBack = onBack,
        onFontScale = { scale -> scope.launch { preferences.setFontScale(scale) } },
        onTurnSpeed = { speed -> scope.launch { preferences.setTurnSpeed(speed) } },
        onReduceMotion = { enabled -> scope.launch { preferences.setReduceMotion(enabled) } },
        onDismissResetNotice = { scope.launch { preferences.acknowledgePreferencesReset() } },
        modifier = modifier,
    )
}

@Composable
internal fun ReaderSettingsScreen(
    fontScale: Float,
    turnSpeed: ReaderTurnSpeed,
    reduceMotion: Boolean,
    resetNotice: Boolean,
    onBack: () -> Unit,
    onFontScale: (Float) -> Unit,
    onTurnSpeed: (ReaderTurnSpeed) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onDismissResetNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            .testTag("reader_settings"),
    ) {
        DiaryTopBar(title = stringResource(R.string.reader_settings_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = InkDimens.pagePadding()),
        ) {
            Spacer(Modifier.height(8.dp))
            if (resetNotice) {
                Surface(
                    shape = RoundedCornerShape(InkRadius.base),
                    color = colors.panel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_settings_reset_notice"),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            stringResource(R.string.preferences_reset_notice),
                            style = InkType.emptyBody,
                            color = colors.ink,
                        )
                        TextButton(
                            onClick = onDismissResetNotice,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("reader_settings_reset_dismiss"),
                        ) {
                            Text(stringResource(R.string.preferences_reset_dismiss), color = colors.primary)
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
            }

            Text(
                stringResource(R.string.reader_settings_font_title),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(6.dp))
            val normalizedFont = ReaderFontScale.normalize(fontScale)
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                FontOptionRow(
                    label = R.string.reader_font_small,
                    selected = normalizedFont == ReaderFontScale.SMALL,
                    tag = "reader_settings_font_small",
                    onClick = { onFontScale(ReaderFontScale.SMALL) },
                )
                FontOptionRow(
                    label = R.string.reader_font_normal,
                    selected = normalizedFont == ReaderFontScale.NORMAL,
                    tag = "reader_settings_font_normal",
                    onClick = { onFontScale(ReaderFontScale.NORMAL) },
                )
                FontOptionRow(
                    label = R.string.reader_font_large,
                    selected = normalizedFont == ReaderFontScale.LARGE,
                    tag = "reader_settings_font_large",
                    onClick = { onFontScale(ReaderFontScale.LARGE) },
                )
            }

            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.reader_settings_speed_title),
                style = InkType.sectionHeading,
                color = colors.ink,
            )
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                SpeedOptionRow(
                    label = R.string.reader_settings_speed_slow,
                    selected = turnSpeed == ReaderTurnSpeed.SLOW,
                    tag = "reader_settings_speed_slow",
                    onClick = { onTurnSpeed(ReaderTurnSpeed.SLOW) },
                )
                SpeedOptionRow(
                    label = R.string.reader_settings_speed_normal,
                    selected = turnSpeed == ReaderTurnSpeed.NORMAL,
                    tag = "reader_settings_speed_normal",
                    onClick = { onTurnSpeed(ReaderTurnSpeed.NORMAL) },
                )
                SpeedOptionRow(
                    label = R.string.reader_settings_speed_fast,
                    selected = turnSpeed == ReaderTurnSpeed.FAST,
                    tag = "reader_settings_speed_fast",
                    onClick = { onTurnSpeed(ReaderTurnSpeed.FAST) },
                )
            }

            Spacer(Modifier.height(24.dp))
            Surface(
                shape = RoundedCornerShape(InkRadius.base),
                color = colors.panel,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .toggleable(
                            value = reduceMotion,
                            role = Role.Switch,
                            onValueChange = onReduceMotion,
                        )
                        .testTag("reader_settings_reduce_motion")
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.reader_settings_reduce_motion),
                            style = InkType.buttonPrimary,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.reader_settings_reduce_motion_desc),
                            style = InkType.chip,
                            color = colors.muted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = reduceMotion, onCheckedChange = null)
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun FontOptionRow(label: Int, selected: Boolean, tag: String, onClick: () -> Unit) {
    OptionRow(
        label = stringResource(label),
        selected = selected,
        tag = tag,
        onClick = onClick,
        labelStyle = if (selected) InkType.buttonPrimary else InkType.emptyBody,
    )
}

@Composable
private fun SpeedOptionRow(label: Int, selected: Boolean, tag: String, onClick: () -> Unit) {
    OptionRow(
        label = stringResource(label),
        selected = selected,
        tag = tag,
        onClick = onClick,
        labelStyle = if (selected) InkType.buttonPrimary else InkType.emptyBody,
    )
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    labelStyle: androidx.compose.ui.text.TextStyle,
) {
    val colors = Ink.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .testTag(tag)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.primary,
                unselectedColor = colors.muted,
            ),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = labelStyle, color = colors.ink)
    }
}
