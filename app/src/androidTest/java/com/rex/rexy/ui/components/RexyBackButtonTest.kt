package com.rex.rexy.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.rex.rexy.feature.home.MostPlayedScreen
import com.rex.rexy.feature.library.LibraryDetailList
import com.rex.rexy.feature.settings.SettingsBackButton
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RexyBackButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allPageBackActionsRemainAccessibleAndRespectDisabledState() {
        val page = mutableStateOf(0)
        val enabled = mutableStateOf(false)
        val dark = mutableStateOf(true)
        var backs = 0

        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                when (page.value) {
                    0 -> SettingsBackButton(onClick = { backs++ }, enabled = enabled.value)
                    1 -> LibraryDetailList(onBack = { backs++ }) {
                        item { Text("Songs") }
                    }
                    else -> MostPlayedScreen(
                        songs = emptyList(), currentSong = null,
                        onBack = { backs++ }, onSongSelected = {}
                    )
                }
            }
        }

        val back = compose.onNodeWithContentDescription("Back")
        back.assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { enabled.value = true }
        back.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, backs)
            page.value = 1
            dark.value = false
        }
        back.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(2, backs)
            page.value = 2
        }
        back.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(3, backs) }
    }
}
