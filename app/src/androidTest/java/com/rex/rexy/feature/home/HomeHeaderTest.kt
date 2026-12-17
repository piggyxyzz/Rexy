package com.rex.rexy.feature.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun profileIconRetainsSettingsActionInBothAppearances() {
        val dark = mutableStateOf(true)
        var opens = 0
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                HomeHeader(timeGreeting = "Good morning", onOpenSettings = { opens++ })
            }
        }
        val settings = compose.onNodeWithContentDescription("Settings")
        settings.assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(1, opens)
            dark.value = false
        }
        settings.assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(2, opens) }
    }
}
