package dev.localdiary.app.feature.startup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.localdiary.app.R
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkType

@Composable
fun StartupCheckingScreen(modifier: Modifier = Modifier) {
    val colors = Ink.colors
    Box(
        modifier = modifier.fillMaxSize().background(colors.background).systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.app_name), style = InkType.wordmark, color = colors.ink)
            Text(
                stringResource(R.string.startup_checking),
                style = InkType.emptyBody,
                color = colors.muted,
            )
        }
    }
}

@Composable
fun StartupFailureScreen(
    message: String?,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.startup_failed_title),
            style = InkType.sectionHeading,
            color = colors.ink,
            modifier = Modifier.testTag("startup_failure_title"),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.startup_failed_message),
            style = InkType.emptyBody,
            color = colors.ink,
        )
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.startup_error_detail, message),
                style = InkType.tiny,
                color = colors.muted,
                modifier = Modifier.testTag("startup_error_detail"),
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("startup_retry"),
        ) {
            Text(stringResource(R.string.startup_retry), style = InkType.buttonPrimary)
        }
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onExit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("startup_exit"),
        ) {
            Text(stringResource(R.string.startup_exit))
        }
    }
}
