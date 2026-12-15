package com.rex.rexy.ui.player

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RexySeekBarTest {
    @get:Rule val compose = createComposeRule()

    private val position = mutableLongStateOf(10_000L)
    private val enabled = mutableStateOf(true)
    private var preview: Long? = null
    private val seeks = mutableListOf<Long>()

    @Test
    fun tapDragAndSetProgressKeepTheirLatestPreviewUntilPlaybackCatchesUp() {
        setContent()
        val bar = compose.onNodeWithTag("seek")
        bar.performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(50_000L, preview)
            assertEquals(listOf(50_000L), seeks)
        }

        bar.performTouchInput {
            down(Offset(width * 0.25f, center.y))
            moveTo(Offset(width * 0.70f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(70_000L, preview)
            assertEquals(listOf(50_000L, 70_000L), seeks)
        }

        compose.onNodeWithContentDescription("Playback position")
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(70_200f)) }
        compose.runOnIdle {
            assertEquals(70_200L, preview)
            assertEquals(listOf(50_000L, 70_000L, 70_200L), seeks)
            position.longValue = 70_000L
        }
        compose.runOnIdle {
            assertEquals(70_200L, preview)
            position.longValue = 70_200L
        }
        compose.runOnIdle { assertNull(preview) }
    }

    @Test
    fun cancellingADragRestoresThePendingSeekAndDisablingRemovesTheAction() {
        setContent()
        val bar = compose.onNodeWithTag("seek")
        bar.performTouchInput { click(center) }
        bar.performTouchInput {
            down(center)
            moveTo(Offset(width * 0.75f, center.y))
        }
        compose.runOnIdle { assertEquals(75_000L, preview) }
        bar.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(50_000L, preview)
            assertEquals(listOf(50_000L), seeks)
            enabled.value = false
        }
        compose.onNodeWithContentDescription("Playback position").assertDoesNotExist()
        bar.performTouchInput { click(centerRight) }
        compose.runOnIdle { assertEquals(listOf(50_000L), seeks) }
    }

    private fun setContent() {
        compose.setContent {
            MaterialTheme {
                RexySeekBar(
                    playbackPosition = position,
                    durationMs = 100_000L,
                    expansion = 1f,
                    onSeek = { seeks.add(it) },
                    onScrubPreview = { preview = it },
                    modifier = Modifier.fillMaxWidth().testTag("seek"),
                    enabled = enabled.value
                )
            }
        }
    }
}
