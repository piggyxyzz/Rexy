package com.rex.rexy.ui.player

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MotionChoreographyTest {
    private val motionScale = object : MotionDurationScale {
        override var scaleFactor = 1f
    }
    @get:Rule val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun committedArtworkKeepsItsReleasePositionAndVelocityAndReusesTheLayerOnReversal() {
        val first = song(1)
        val second = song(2)
        lateinit var motion: PlayerTrackMotion
        compose.setContent {
            val scope = rememberCoroutineScope()
            val state = remember { PlayerTrackMotion(first, scope) }
            SideEffect { motion = state }
            Box {}
        }
        compose.mainClock.autoAdvance = false
        lateinit var original: TrackLayer
        compose.runOnIdle {
            original = motion.layers.single()
            motion.grab(full = true)
            motion.drag(full = true, distance = -60f)
            assertTrue(motion.release(full = true, velocity = 0f, limit = 105f))
            motion.returnToCenter()
        }
        compose.mainClock.advanceTimeBy(400)
        compose.runOnIdle {
            assertEquals(listOf(original), motion.layers)
            assertEquals(0f, original.position, 0.5f)
            motion.grab(full = true)
            motion.drag(full = true, distance = -80f)
            assertTrue(motion.release(full = true, velocity = -800f, limit = 105f))
            motion.expectTrack(1, 1)
            motion.show(second, index = 1, travel = 56f)
            assertEquals(-44f, original.position, 0.01f)
            assertEquals(-440f, original.velocity, 0.01f)
        }
        compose.mainClock.advanceTimeBy(48)
        compose.runOnIdle {
            assertTrue(original.position < -44f)
            val rendered = original.position
            motion.expectTrack(0, -1)
            motion.show(first, index = 0, travel = 56f)
            assertSame(original, motion.layers.last())
            assertEquals(rendered, original.position, 0.01f)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(listOf(original), motion.layers)
            assertEquals(0f, original.position, 0.01f)
        }
    }

    @Test
    fun aTapDoesNotStopTheReturnSpringAndAnUpwardRegrabCanReverseDismissal() {
        var visible by mutableStateOf(true)
        var dismissals = 0
        compose.setContent {
            RexyTheme(darkTheme = true) {
                if (visible) RexyPlayerSheet(
                    "Motion sheet",
                    rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    onDismiss = { dismissals++; visible = false }
                ) {
                    LazyColumn(Modifier.height(250.dp).testTag("sheet body")) {
                        items(30) { Text("Song $it", Modifier.height(48.dp)) }
                    }
                }
            }
        }
        val list = compose.onNodeWithTag("sheet body", useUnmergedTree = true)
        list.assertIsDisplayed()
        val rest = list.fetchSemanticsNode().boundsInRoot.top
        val dp = compose.density.density
        compose.mainClock.autoAdvance = false
        list.performTouchInput {
            down(Offset(center.x, 20 * dp))
            moveTo(Offset(center.x, 70 * dp), delayMillis = 300)
        }
        compose.mainClock.advanceTimeByFrame()
        val pulled = list.fetchSemanticsNode().boundsInRoot.top
        assertTrue(pulled > rest + 20 * dp)
        list.performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        list.performTouchInput { down(Offset(center.x, 12 * dp)) }
        compose.mainClock.advanceTimeBy(100)
        assertTrue(list.fetchSemanticsNode().boundsInRoot.top < pulled)
        list.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(rest, list.fetchSemanticsNode().boundsInRoot.top, 1f)

        list.performTouchInput {
            swipe(Offset(center.x, 20 * dp), Offset(center.x, 145 * dp), durationMillis = 260)
        }
        compose.mainClock.advanceTimeBy(32)
        val exiting = list.fetchSemanticsNode().boundsInRoot.top
        assertTrue(exiting > rest + 88 * dp)
        list.performTouchInput {
            down(Offset(center.x, 14 * dp))
            moveTo(Offset(center.x, -32 * dp), delayMillis = 16)
            moveTo(Offset(center.x, -125 * dp), delayMillis = 16)
        }
        compose.mainClock.advanceTimeByFrame()
        val regrabbed = list.fetchSemanticsNode().boundsInRoot.top
        assertTrue("The sheet should move up from $exiting when re-grabbed, but was at $regrabbed",
            regrabbed < exiting - 40 * dp)
        list.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        list.assertIsDisplayed()
        assertEquals(rest, list.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle { assertEquals(0, dismissals) }

        list.performTouchInput { swipeDown(durationMillis = 300) }
        compose.waitUntil(5_000) { !visible }
        compose.runOnIdle { assertEquals(1, dismissals) }
    }

    @Test
    fun nonScrollingBodyIgnoresHorizontalDragAndCancellationButDismissesOnRelease() {
        var visible by mutableStateOf(true)
        compose.setContent {
            RexyTheme {
                if (visible) RexyPlayerSheet(
                    "Motion sheet",
                    rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    onDismiss = { visible = false }
                ) {
                    Box(Modifier.fillMaxWidth().height(245.dp).testTag("non-scrolling body"))
                }
            }
        }
        val body = compose.onNodeWithTag("non-scrolling body")
        body.performTouchInput { swipeRight() }
        body.assertIsDisplayed()

        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, height * 0.44f))
            cancel()
        }
        body.assertIsDisplayed()

        body.performTouchInput { swipeDown(durationMillis = 400) }
        body.assertDoesNotExist()
    }

    @Test
    fun trackAndSheetFinishWithAnimationsDisabled() {
        motionScale.scaleFactor = 0f
        val first = song(1)
        val second = song(2)
        lateinit var motion: PlayerTrackMotion
        var visible by mutableStateOf(true)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val state = remember { PlayerTrackMotion(first, scope) }
            SideEffect { motion = state }
            RexyTheme {
                if (visible) RexyPlayerSheet("Motion sheet", rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    onDismiss = { visible = false }) {
                    Text("Content")
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle { motion.show(second, 1, 56f) }
        compose.onNodeWithContentDescription("Dismiss sheet").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle {
            assertEquals(second, motion.layers.single().song)
            assertEquals(0f, motion.layers.single().position, 0.01f)
        }
        compose.onNodeWithText("Motion sheet").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    private fun song(id: Long) = LocalSong(id, "Track $id", "Rexy", 60_000L, Uri.parse("file:///motion-$id.mp3"))
}
