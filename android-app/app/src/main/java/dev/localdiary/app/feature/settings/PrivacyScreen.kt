package dev.localdiary.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.localdiary.app.R
import dev.localdiary.app.ui.components.DiaryTopBar
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType

@Composable
fun PrivacyScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ink.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            .testTag("privacy_screen"),
    ) {
        DiaryTopBar(title = stringResource(R.string.privacy_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = InkDimens.pagePadding()),
        ) {
            Spacer(Modifier.height(8.dp))
            PrivacySection(R.string.privacy_local_title, R.string.privacy_local_body)
            PrivacySection(R.string.privacy_uninstall_title, R.string.privacy_uninstall_body)
            PrivacySection(R.string.privacy_backup_title, R.string.privacy_backup_body)
            PrivacySection(R.string.privacy_lock_title, R.string.privacy_lock_body)
            PrivacySection(R.string.privacy_system_title, R.string.privacy_system_body)
            PrivacySection(R.string.privacy_logs_title, R.string.privacy_logs_body)
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun PrivacySection(title: Int, body: Int) {
    val colors = Ink.colors
    Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
        Text(
            stringResource(title),
            style = InkType.sectionHeading,
            color = colors.ink,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(body),
            style = InkType.emptyBody,
            color = colors.ink,
        )
    }
}
