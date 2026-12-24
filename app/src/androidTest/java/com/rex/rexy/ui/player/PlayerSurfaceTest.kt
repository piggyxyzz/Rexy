package com.rex.rexy.ui.player

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.theme.LightColorScheme
import com.rex.rexy.ui.theme.onAtmosphereVariant
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlayerSurfaceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun artworkGradientKeepsControlsReadable() {
        var accent by mutableStateOf(Color.White)
        compose.setContent {
            RexyTheme(darkTheme = false) {
                ArtworkAtmosphere(accent, 1f, Modifier.fillMaxSize().testTag("atmosphere"))
            }
        }
        for (color in listOf(Color.White, Color.Black, Color.Blue, Color.Red, Color.Cyan, Color.Magenta)) {
            compose.runOnIdle { accent = color }
            val pixels = compose.onNodeWithTag("atmosphere").captureToImage().toPixelMap()
            for (x in 1..9) {
                for (y in 1..9) {
                    val fill = pixels[pixels.width * x / 10, pixels.height * y / 10]
                    val ink = when (y) {
                        1, 2 -> LightColorScheme.onAtmosphereVariant
                        in 6..9 -> LightColorScheme.onSurfaceVariant
                        else -> LightColorScheme.onSurface
                    }
                    val ratio = (fill.luminance() + 0.05f) / (ink.luminance() + 0.05f)
                    assertTrue("Contrast $ratio for $color at $x,$y", ratio >= 4.5f)
                }
            }
        }
    }

    @Test
    fun switchingAppearanceDuringPlaybackKeepsExpandedControlsAndUpdatesTheTintImmediately() {
        val song = LocalSong(1L, "Track", "Artist", 100_000L, Uri.EMPTY)
        val playing = PlaybackUiState(song = song, isPlaying = true, durationMs = song.durationMs)
        val position = mutableLongStateOf(20_000L)
        var dark by mutableStateOf(true)
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                RexyPlayerHost(
                    librarySong = null, library = emptyList(), onOpenGroup = { _, _ -> },
                    state = playing, playbackPosition = position, openRequest = 1,
                    onTogglePlayback = {}, onSeek = {}, onReliveMoment = { _, _ -> },
                    readLyricPosition = { null }, onSkipPrevious = { null }, onSkipNext = { null },
                    onQueueTrackSelected = { false }, onQueueTrackMoved = { _, _ -> false },
                    onDetailedProgressChanged = {}, modifier = Modifier.testTag("player")
                )
            }
        }
        compose.onNodeWithContentDescription("Open Up Next queue").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        for (appearance in listOf(false, true)) {
            compose.runOnIdle {
                position.longValue += 1000L
                dark = appearance
            }
            compose.mainClock.advanceTimeBy(48L)
            compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
            compose.onNodeWithContentDescription("Open Up Next queue").assertIsDisplayed()
            val pixels = compose.onNodeWithTag("player").captureToImage().toPixelMap()
            val edge = pixels[2, pixels.height / 4].luminance()
            assertTrue("Unexpected player luminance $edge", if (dark) edge < 0.1f else edge > 0.75f)
        }
    }
}
