package dev.localdiary.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmptyHomeTest {
    @get:Rule(order = 0)
    val resetDatabaseRule = object : ExternalResource() {
        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.deleteDatabase("diary.db")
            context.deleteDatabase("diary.db-wal")
            context.deleteDatabase("diary.db-shm")
        }
    }

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyHomeShowsEmptyGuide() {
        val strings = composeRule.activity
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule
                .onAllNodesWithText(strings.getString(R.string.home_empty_create))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule
            .onNodeWithText(strings.getString(R.string.brand_wordmark))
            .assertIsDisplayed()
        composeRule
            .onNodeWithText(strings.getString(R.string.home_empty_create))
            .assertIsDisplayed()
        composeRule
            .onNodeWithText(strings.getString(R.string.home_empty_restore))
            .assertIsDisplayed()
    }
}