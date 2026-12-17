package com.rex.rexy.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGesturePolicyTest {
    @Test
    fun trackFlickCanCommitInEitherDirection() {
        assertNull(PlayerGesturePolicy.trackTarget(-35f, 100f, true, 0f))
        assertEquals(PlayerTrackDirection.Next, PlayerGesturePolicy.trackTarget(-35f, 100f, true, -750f))
        assertEquals(PlayerTrackDirection.Previous, PlayerGesturePolicy.trackTarget(35f, 100f, true, 750f))
        assertEquals(PlayerTrackDirection.Next, PlayerGesturePolicy.trackTarget(-120f, 100f, true, 0f))
    }

    @Test
    fun trackFlickRequiresDeliberateMotionAndCanBeCancelledOrReversed() {
        assertNull(PlayerGesturePolicy.trackTarget(10f, 100f, true, 2_000f))
        assertNull(PlayerGesturePolicy.trackTarget(-120f, 100f, false, -750f))
        assertNull(PlayerGesturePolicy.trackTarget(-120f, 100f, true, 750f))
    }

    @Test
    fun deliberateDragsCanLeaveEitherEndpoint() {
        assertTrue(PlayerGesturePolicy.expansionTarget(0f, 0.2f, 0.15f, 0f))
        assertFalse(PlayerGesturePolicy.expansionTarget(1f, 0.8f, 0.15f, 0f))
    }

    @Test
    fun shortFlicksCommitInTheReleaseDirection() {
        val upward = PlayerGesturePolicy.expansionVelocity(-1_200f, 600f)
        val downward = PlayerGesturePolicy.expansionVelocity(1_200f, 600f)

        assertFalse(PlayerGesturePolicy.expansionTarget(0f, 0.05f, 0.15f, 0f))
        assertTrue(PlayerGesturePolicy.expansionTarget(0f, 0.05f, 0.15f, upward))
        assertFalse(PlayerGesturePolicy.expansionTarget(1f, 0.95f, 0.15f, downward))
    }

    @Test
    fun regrabCanReverseAnInFlightSettle() {
        assertFalse(PlayerGesturePolicy.expansionTarget(0.7f, 0.5f, 0.15f, 0f))
        assertTrue(PlayerGesturePolicy.expansionTarget(0.3f, 0.5f, 0.15f, 0f))
    }

    @Test
    fun reversalAtTheBoundaryUsesTheVisiblePosition() {
        val fullyOpen = PlayerGesturePolicy.expansionDelta(0.8f, -400f, 600f)
        val reversed = PlayerGesturePolicy.expansionDelta(fullyOpen, 100f, 600f)

        assertFalse(PlayerGesturePolicy.expansionTarget(1f, reversed, 0.15f, 0f))
    }

    @Test
    fun expandedControlsRequireTheOpenDestinationAndAnUnobstructedSurface() {
        assertFalse(PlayerGesturePolicy.expandedControlsEnabled(false, 0.99f, false, false))
        assertFalse(PlayerGesturePolicy.expandedControlsEnabled(true, 0.5f, false, false))
        assertFalse(PlayerGesturePolicy.expandedControlsEnabled(true, 1f, true, false))
        assertFalse(PlayerGesturePolicy.expandedControlsEnabled(true, 1f, false, true))
        assertTrue(PlayerGesturePolicy.expandedControlsEnabled(true, 1f, false, false))
    }

    @Test
    fun backReversesOpeningAndOwnsBackUntilThePlayerHasCollapsed() {
        assertEquals(PlayerBackAction.Collapse, back(expanded = true, expansion = 0.3f))
        assertEquals(PlayerBackAction.Collapse, back(expanded = false, expansion = 0.3f, dragging = true))
        assertEquals(PlayerBackAction.Wait, back(expanded = false, expansion = 0.3f))
        assertNull(back(expanded = false, expansion = 0f))
    }

    @Test
    fun repeatedBackDuringAnOverlayExitDoesNotCollapseThePlayer() {
        assertEquals(PlayerBackAction.CloseQueue, back(queueOpen = true, queueProgress = 0.3f))
        assertEquals(PlayerBackAction.Wait, back(queueProgress = 0.3f))
        assertEquals(PlayerBackAction.CloseLyrics, back(lyricsOpen = true, lyricsProgress = 0.3f))
        assertEquals(PlayerBackAction.Wait, back(lyricsProgress = 0.3f))
        assertEquals(PlayerBackAction.Collapse, back())
    }

    @Test
    fun lyricsCanReverseFromTheirRenderedPositionAndCancelToTheOriginalTarget() {
        val closing = PlayerGesturePolicy.lyricsProgress(0.62f, 40f, 260f)
        assertEquals(0.466f, closing, 0.001f)
        assertFalse(PlayerGesturePolicy.lyricsTarget(0.62f, closing, 40f, 110f, true, true))
        assertTrue(PlayerGesturePolicy.lyricsTarget(0.62f, closing, 40f, 110f, false, true))

        val opening = PlayerGesturePolicy.lyricsProgress(0.39f, -35f, 260f)
        assertEquals(0.525f, opening, 0.001f)
        assertTrue(PlayerGesturePolicy.lyricsTarget(0.39f, opening, -35f, 110f, true, false))
        assertFalse(PlayerGesturePolicy.lyricsTarget(0.39f, opening, -35f, 110f, false, false))
    }

    @Test
    fun theMovingCoverCanBeRegrabbedWhileTheLyricsListKeepsScroll() {
        assertEquals(PlayerGestureMode.LyricsTransition,
            PlayerGesturePolicy.classify(true, true, false, 0f, 20f, lyricsSettling = true))
        assertNull(PlayerGesturePolicy.classify(true, false, false, 0f, 20f, lyricsSettling = true))
        assertEquals(PlayerGestureMode.PlayerExpansion,
            PlayerGesturePolicy.classify(true, false, true, 0f, 20f))
        assertEquals(PlayerGestureMode.TrackSwipe,
            PlayerGesturePolicy.classify(false, true, false, 20f, 0f))
    }

    private fun back(
        expanded: Boolean = true,
        expansion: Float = 1f,
        dragging: Boolean = false,
        queueOpen: Boolean = false,
        queueProgress: Float = 0f,
        lyricsOpen: Boolean = false,
        lyricsProgress: Float = 0f
    ) = PlayerGesturePolicy.backAction(
        expanded, dragging, expansion, queueOpen, queueProgress, lyricsOpen, false, lyricsProgress
    )
}
