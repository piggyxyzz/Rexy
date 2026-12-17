package com.rex.rexy.feature.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rex.rexy.ui.app.LocalMusicSettingsRequired
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MusicAccessTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun songsDistinguishesPermissionSettingsAndEmptyLibrary() {
        val granted = mutableStateOf(false)
        val settings = mutableStateOf(false)
        var requests = 0
        compose.setContent {
            RexyTheme {
                CompositionLocalProvider(LocalMusicSettingsRequired provides settings.value) {
                    LocalMusicScreen(
                        onBack = {}, onSongSelected = { _, _ -> }, currentSong = null,
                        active = false, isPlaying = false, onPlay = {}, onShuffle = {},
                        songs = emptyList(), permissionGranted = granted.value,
                        isLoading = false, hasError = false, onRequestMusicPermission = { requests++ }
                    )
                }
            }
        }
        compose.onNodeWithText("Surprisingly, no songs.").assertIsDisplayed()
        compose.onNodeWithText("No local music found.").assertDoesNotExist()
        compose.onNodeWithText("Allow music access").performClick()
        compose.runOnIdle {
            assertEquals(1, requests)
            settings.value = true
        }
        compose.onNodeWithText("Open app settings").performClick()
        compose.runOnIdle {
            assertEquals(2, requests)
            granted.value = true
        }
        compose.onNodeWithText("Open app settings").assertDoesNotExist()
        compose.onNodeWithText("Surprisingly, no songs.").assertDoesNotExist()
        compose.onNodeWithText("No local music found.").assertIsDisplayed()
    }
}
