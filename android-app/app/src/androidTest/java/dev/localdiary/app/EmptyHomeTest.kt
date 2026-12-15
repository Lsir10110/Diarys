package dev.localdiary.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmptyHomeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyHomeShowsEmptyGuide() {
        val strings = composeRule.activity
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
