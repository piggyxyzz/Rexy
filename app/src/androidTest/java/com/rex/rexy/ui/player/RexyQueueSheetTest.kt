package com.rex.rexy.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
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
    fun cancelledRejectedAndAcceptedDragsReconcileByEntry() {
        val original = List(5) { QueueTrack(it, "Track $it", "Artist", entryId = "entry-$it") }
        var playback by mutableStateOf(
            PlaybackUiState(queue = original, currentIndex = 1, currentQueueEntryId = "entry-1")
        )
        var dark by mutableStateOf(false)
        val moves = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                RexyQueueSheet(
                    sourceBounds = null, panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    progress = { 1f }, interactive = true, onDismiss = {}, state = playback,
                    onGrab = {}, onDragBy = { _, _ -> 0f }, onDragFinished = { _, _ -> },
                    onTrackSelected = {}, onTrackMoved = { from, to ->
                        moves.add(from to to)
                        moves.size > 1
                    }
                )
            }
        }
        fun handle(index: Int) = compose.onNodeWithContentDescription("Reorder Track $index", useUnmergedTree = true)
        fun top(index: Int) = handle(index).fetchSemanticsNode().boundsInRoot.top
        fun move(cancelled: Boolean) {
            handle(1).performTouchInput {
                down(center)
                repeat(18) { moveTo(center + Offset(0f, height * (it + 1) / 6f)) }
                if (cancelled) cancel() else up()
            }
            compose.waitForIdle()
        }
        val oldTop = top(1)
        val target = top(3)
        move(cancelled = true)
        check(moves.isEmpty())
        assertEquals(oldTop, top(1), 1f)
        move(cancelled = false)
        assertEquals(oldTop, top(1), 1f)
        move(cancelled = false)
        assertEquals(listOf(1 to 3, 1 to 3), moves)
        assertEquals(target, top(1), 1f)
        compose.runOnIdle {
            dark = true
            playback = playback.copy(isPlaying = true)
        }
        assertEquals(target, top(1), 1f)
        compose.runOnIdle {
            val moved = original.toMutableList().apply { add(3, removeAt(1)) }
            playback = playback.copy(queue = moved.mapIndexed { i, track -> track.copy(index = i) }, currentIndex = 3)
        }
        assertEquals(target, top(1), 1f)
        val up = handle(1).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Move up" }
        compose.runOnIdle { check(up.action()) }
        assertEquals(3 to 2, moves.last())
    }

    @Test
    fun legacyDuplicatesKeepDistinctAccessibleMoveTargets() {
        val tracks = List(3) { QueueTrack(it, "Duplicate", "Artist") }
        val moves = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            RexyTheme {
                RexyQueueSheet(
                    sourceBounds = null,
                    panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    progress = { 1f },
                    interactive = true,
                    onDismiss = {},
                    state = PlaybackUiState(queue = tracks, currentIndex = 1),
                    onGrab = {},
                    onDragBy = { _, _ -> 0f },
                    onDragFinished = { _, _ -> },
                    onTrackSelected = {},
                    onTrackMoved = { from, target -> moves.add(from to target) }
                )
            }
        }
        val handles = compose.onAllNodesWithContentDescription("Reorder Duplicate", useUnmergedTree = true)
        val actions = List(3) { handles[it].fetchSemanticsNode().config[SemanticsActions.CustomActions] }
        assertEquals(listOf("Move down"), actions.first().map { it.label })
        assertEquals(listOf("Move up"), actions.last().map { it.label })
        compose.runOnIdle {
            for (action in actions[1]) check(action.action())
            assertEquals(listOf(1 to 0, 1 to 2), moves)
        }
    }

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
