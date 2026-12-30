package com.rex.rexy.ui.player

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.components.RexySearchFocusHost
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RexyPlayerInteractionTest {
    private val motionScale = object : MotionDurationScale {
        override var scaleFactor = 1f
    }
    @get:Rule val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun expandingFromSearchLeavesTheFirstLyricsTapAvailable() {
        val query = mutableStateOf("")
        compose.setContent {
            RexyTheme {
                RexySearchFocusHost {
                    RexySearchField(query.value, { query.value = it }, "Search")
                    TestPlayer(openRequest = 0)
                }
            }
        }

        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("fixture")
        field.assertIsFocused()
        val mini = compose.onNodeWithText("Test track")
        val travel = with(compose.density) { 250.dp.toPx() }
        mini.performTouchInput { swipeUp(startY = centerY, endY = centerY - travel) }
        compose.onNodeWithContentDescription("Open lyrics").performTouchInput { click() }
        compose.onAllNodesWithContentDescription("Close lyrics")[0].assertExists()
        field.assertIsNotFocused().assertTextContains("fixture")
    }

    @Test
    fun backReversesExpansionAndStaysWithThePlayerUntilCollapseFinishes() {
        val openRequest = mutableIntStateOf(0)
        var underlyingBacks = 0
        lateinit var sendBack: () -> Unit
        compose.setContent {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect { sendBack = dispatcher::onBackPressed }
            BackHandler { underlyingBacks++ }
            TestPlayer(openRequest.intValue)
        }

        val queue = compose.onNodeWithContentDescription("Open Up Next queue")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { openRequest.intValue++ }
        compose.mainClock.advanceTimeBy(80L)
        queue.assertDoesNotExist()
        compose.runOnIdle { sendBack() }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            sendBack()
            assertEquals(0, underlyingBacks)
        }

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        queue.assertDoesNotExist()
        compose.runOnIdle {
            sendBack()
            assertEquals(1, underlyingBacks)
            openRequest.intValue++
        }
        queue.assertIsEnabled()
    }

    @Test
    fun movingLyricsArtworkCanBeRegrabbedAndCancelledOrReversed() {
        compose.setContent { TestPlayer(openRequest = 1) }
        val openLyrics = compose.onNodeWithContentDescription("Open lyrics")
        openLyrics.assertIsEnabled()

        fun regrabOpeningLyrics(cancelGesture: Boolean) {
            compose.mainClock.autoAdvance = false
            openLyrics.performClick()
            compose.mainClock.advanceTimeBy(128L)
            val closeNodes = compose.onAllNodesWithContentDescription("Close lyrics")
            val artworkIndex = closeNodes.fetchSemanticsNodes().withIndex()
                .minBy { it.value.boundsInRoot.top }.index
            val travel = with(compose.density) { 150.dp.toPx() }
            closeNodes[artworkIndex].performTouchInput {
                down(center)
                moveTo(center + Offset(0f, travel))
                if (cancelGesture) cancel() else up()
            }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }

        regrabOpeningLyrics(cancelGesture = true)
        openLyrics.assertDoesNotExist()
        compose.onAllNodesWithContentDescription("Close lyrics")[0].performClick()
        openLyrics.assertIsEnabled()

        regrabOpeningLyrics(cancelGesture = false)
        openLyrics.assertIsEnabled()
    }

    @Test
    fun disabledAnimationsKeepOpenAndBackActionsAvailable() {
        motionScale.scaleFactor = 0f
        val openRequest = mutableIntStateOf(0)
        lateinit var sendBack: () -> Unit
        compose.setContent {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect { sendBack = dispatcher::onBackPressed }
            TestPlayer(openRequest.intValue)
        }
        val queue = compose.onNodeWithContentDescription("Open Up Next queue")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { openRequest.intValue++ }
        compose.mainClock.advanceTimeBy(96L)
        queue.assertIsEnabled()

        compose.runOnIdle { sendBack() }
        compose.mainClock.advanceTimeBy(96L)
        queue.assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    @Composable
    private fun TestPlayer(openRequest: Int) {
        val playback = remember {
            val song = LocalSong(1L, "Test track", "Rexy", 100_000L, Uri.parse("file:///interaction-test.mp3"))
            PlaybackUiState(song = song)
        }
        val position = remember { mutableLongStateOf(0L) }
        RexyTheme {
            RexyPlayerHost(
                librarySong = null,
                library = emptyList(),
                onOpenGroup = { _, _ -> },
                state = playback,
                playbackPosition = position,
                openRequest = openRequest,
                onTogglePlayback = {},
                onSeek = {},
                onReliveMoment = { _, _ -> },
                readLyricPosition = { null },
                onSkipPrevious = { null },
                onSkipNext = { null },
                onQueueTrackSelected = { false },
                onQueueTrackMoved = { _, _ -> false },
                onDetailedProgressChanged = {}
            )
        }
    }
}
