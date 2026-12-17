package com.rex.rexy.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualFadeTest {
    @Test fun envelopeIsSmoothMonotonicAndClamped() {
        val down = (0L..2_000L step 25L).map { fadeGainAt(1f, 0f, it, 2_000L) }
        assertEquals(1f, down.first(), 0f)
        assertEquals(0f, down.last(), 0f)
        assertEquals(0.5f, fadeGainAt(1f, 0f, 1_000L, 2_000L), 0.0001f)
        assertTrue(down.zipWithNext().all { (a, b) -> a >= b })
        assertEquals(0f, fadeGainAt(1f, 0f, 8_000L, 2_000L), 0f)
        assertEquals(0f, fadeGainAt(0f, 1f, -1L, 2_000L), 0f)
        assertEquals(1f, fadeGainAt(0f, 1f, 2_000L, 2_000L), 0f)
        assertEquals(0.4f, fadeGainAt(0.4f, 1f, 0L, 250L), 0f)
    }

    @Test fun partialFadesReverseAtTheSameFullRangeRate() {
        assertEquals(2_000L, holdFadeDuration(1f, 0f))
        assertEquals(500L, holdFadeDuration(0.25f, 0f))
        assertEquals(1_000L, holdFadeDuration(0.5f, 1f))
        assertTrue(ManualFadePhase.PartialOut.nextHoldFadesIn(playing = true))
        assertTrue(!ManualFadePhase.PartialIn.nextHoldFadesIn(playing = true))
        assertTrue(ManualFadePhase.FadedPause.nextHoldFadesIn(playing = false))
        val partial = ManualFadeState(ManualFadePhase.PartialOut, 0.42f)
        assertTrue(partial.partial)
        assertTrue(!partial.ramping)
        assertEquals(0.42f, partial.displayGain, 0f)
    }

    @Test fun timerAndManualGainsRemainIndependent() {
        assertEquals(0.125f, combinedPlaybackGain(0.25f, 0.5f), 0f)
        assertEquals(0.5f, combinedPlaybackGain(1f, 0.5f), 0f)
        assertEquals(0.25f, combinedPlaybackGain(0.25f, 1f), 0f)
        assertEquals(0f, combinedPlaybackGain(0f, 1f), 0f)
    }

    @Test fun displayShowsFadeAndTemporarySilenceWithoutChangingBaseline() {
        assertEquals(0.3f, ManualFadeState(ManualFadePhase.Out, 0.3f).displayGain, 0f)
        val paused = ManualFadeState(ManualFadePhase.FadedPause)
        assertEquals(1f, paused.gain, 0f)
        assertEquals(0f, paused.displayGain, 0f)
        assertEquals(1f, ManualFadeState(ManualFadePhase.VolumeOverride, 0.3f).displayGain, 0f)
        assertEquals(1f, ManualFadeState().displayGain, 0f)
    }
}
