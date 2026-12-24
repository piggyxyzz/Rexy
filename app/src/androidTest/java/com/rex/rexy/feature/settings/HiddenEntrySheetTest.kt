package com.rex.rexy.feature.settings

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Rule
import org.junit.Test

class HiddenEntrySheetTest {
    @get:Rule
    val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test fun reducedMotionShowsTheEntireEncounterWithoutWaiting() {
        compose.setContent {
            RexyTheme(darkTheme = false) { HiddenEntrySheet(onDismiss = {}) }
        }
        compose.onNodeWithText("rexy.").assertIsDisplayed()
        compose.onNodeWithText("That's the version number.").assertIsDisplayed()
        compose.onNodeWithText("You're not supposed to be here.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dismiss sheet").assertIsDisplayed()
    }
}
