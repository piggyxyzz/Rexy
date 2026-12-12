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
}
