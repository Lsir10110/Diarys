package dev.localdiary.app.feature.startup

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.localdiary.app.ui.theme.DiaryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StartupScreensTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun failureOffersRetryAndExitWithoutClearingDataLanguage() {
        var retried = 0
        var exited = 0
        rule.setContent {
            DiaryTheme {
                StartupFailureScreen(
                    message = "injected migration failure",
                    onRetry = { retried++ },
                    onExit = { exited++ },
                )
            }
        }

        rule.onNodeWithTag("startup_failure_title").assertIsDisplayed()
        rule.onNodeWithText("原始数据已保留", substring = true).assertIsDisplayed()
        rule.onNodeWithText("injected migration failure", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("startup_retry").assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithTag("startup_exit").assertHeightIsAtLeast(48.dp).performClick()
        rule.runOnIdle {
            assertEquals(1, retried)
            assertEquals(1, exited)
        }
    }

    @Test
    fun checkingShowsBrandAndStatus() {
        rule.setContent { DiaryTheme { StartupCheckingScreen() } }

        rule.onNodeWithText("素记").assertIsDisplayed()
        rule.onNodeWithText("正在准备数据", substring = true).assertIsDisplayed()
    }
}
