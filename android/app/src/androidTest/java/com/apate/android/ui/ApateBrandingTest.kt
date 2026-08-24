package com.apate.android.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apate.android.ui.theme.ApateTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ApateBrandingTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun splashBrandingUsesExactEnglishLabelsOnce() {
        composeRule.setContent {
            ApateTheme {
                ApateBrandingContent()
            }
        }

        composeRule.onAllNodesWithText("Apate").assertCountEquals(1)
        composeRule.onAllNodesWithText("BUILT BY CERBERUS").assertCountEquals(1)
        composeRule.onNodeWithText("Apate").assertIsDisplayed()
        composeRule.onNodeWithText("BUILT BY CERBERUS").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Apate icon").assertIsDisplayed()
    }
}
