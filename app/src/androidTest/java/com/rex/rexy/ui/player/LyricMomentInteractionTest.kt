package com.rex.rexy.ui.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.lyrics.LyricsFailure
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LyricMomentInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun offlineRetryShowsProgressAndDisablesActionInBothAppearances() {
        val dark = mutableStateOf(false)
        val retrying = mutableStateOf(false)
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                LyricsUnavailableState(
                    failure = LyricsFailure.Offline,
                    panelTint = MaterialTheme.colorScheme.surfaceContainerHigh,
                    retrying = retrying.value,
                    onRetry = { retrying.value = true }
                )
            }
        }

        for (darkTheme in listOf(false, true)) {
            compose.runOnIdle {
                dark.value = darkTheme
                retrying.value = false
            }
            compose.onNodeWithText("Lyrics temporarily unavailable").assertIsDisplayed()
            compose.onNodeWithText(LyricsFailure.Offline.message).assertIsDisplayed()
            compose.onNodeWithText("Try again").performClick()
            compose.onNodeWithText("Retrying…").assertIsDisplayed().assertIsNotEnabled()
        }
    }

    @Test
    fun longPressExposesSaveMomentWithoutSeeking() {
        var seek: Long? = null
        var selection: MomentSelection? = null
        val lines = listOf(LyricLine(1000L, "First test line"), LyricLine(3000L, "Second test line"))
        compose.setContent {
            RexyTheme {
                SyncedLyrics(
                    lines = lines,
                    positionMs = { 1000L },
                    onSeek = { seek = it },
                    captureMoment = { MomentSelection(lyricPlaybackPosition(it.timeMs, 250, 10_000L), it.text) },
                    onSaveMoment = { selection = it },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        compose.onNodeWithText("First test line").performTouchInput { longClick() }
        compose.onNodeWithText("Save moment").performClick()
        compose.runOnIdle {
            assertNull(seek)
            assertEquals(MomentSelection(1250L, "First test line"), selection)
        }
        compose.onNodeWithText("First test line").performClick()
        compose.runOnIdle { assertEquals(1000L, seek) }
    }
}
