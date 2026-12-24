package com.rex.rexy.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.QueueTrack
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

class RexyQueueSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun currentDuplicateIsVisibleOnOpenAndPlaybackChangesPreserveTheBrowsingPosition() {
        val tracks = List(60) { index ->
            QueueTrack(
                index = index,
                title = if (index in 18..19) "Duplicate" else "Track $index",
                artist = "Artist",
                entryId = "entry-$index"
            )
        }
        var dark by mutableStateOf(false)
        var playback by mutableStateOf(
            PlaybackUiState(queue = tracks, currentIndex = 19, currentQueueEntryId = "entry-19")
        )
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                RexyQueueSheet(
                    sourceBounds = null,
                    panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    progress = { 1f },
                    interactive = true,
                    onDismiss = {},
                    state = playback,
                    onGrab = {},
                    onDragBy = { _, _ -> 0f },
                    onDragFinished = { _, _ -> },
                    onTrackSelected = {},
                    onTrackMoved = { _, _ -> false }
                )
            }
        }

        val paused = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current track, paused")
        val playing = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current track, playing")
        val active = compose.onNode(hasText("Duplicate") and paused)
        val otherDuplicate = compose.onNode(hasText("Duplicate") and !paused and !playing)
        active.assertIsDisplayed()
        otherDuplicate.assertIsDisplayed()
        assertNotEquals(rowBackground(otherDuplicate), rowBackground(active))

        compose.runOnIdle { dark = true }
        val pausedBackground = rowBackground(active)
        assertNotEquals(rowBackground(otherDuplicate), pausedBackground)
        compose.runOnIdle { playback = playback.copy(isPlaying = true) }
        assertEquals(pausedBackground, rowBackground(compose.onNode(hasText("Duplicate") and playing)))

        val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        list.performScrollToIndex(40)
        val browsed = compose.onNodeWithText("Track 41")
        val top = browsed.fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle {
            playback = playback.copy(currentIndex = 18, currentQueueEntryId = "entry-18")
        }
        browsed.assertIsDisplayed()
        assertEquals(top, browsed.fetchSemanticsNode().boundsInRoot.top, 0f)
    }

    private fun rowBackground(row: androidx.compose.ui.test.SemanticsNodeInteraction) =
        row.captureToImage().toPixelMap().let { it[0, it.height / 2] }
}
