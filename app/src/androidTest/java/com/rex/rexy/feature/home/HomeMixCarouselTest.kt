package com.rex.rexy.feature.home

import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.ui.theme.RexyTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeMixCarouselTest {
    private val motionScale = object : MotionDurationScale {
        override var scaleFactor = 1f
    }
    @get:Rule val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun allMixButtonsKeepTheirGeometryAndRespondWhileTheWidthIsAnimating() {
        val carousel = showCarousel()

        carousel.mixes.forEachIndexed { index, mix ->
            compose.runOnIdle {
                carousel.dark.value = index >= 2
                carousel.pager.requestScrollToPage(index)
            }
            compose.onNodeWithText("Play mix").performClick()
            compose.waitForIdle()
            val playingButton = compose.onNodeWithText("Pause mix")
            val playing = playingButton.fetchSemanticsNode().boundsInRoot
            playingButton.performClick()
            val resumeButton = compose.onNodeWithText("Resume")
            val paused = resumeButton.fetchSemanticsNode().boundsInRoot
            resumeButton.performClick()
            compose.waitForIdle()

            compose.mainClock.autoAdvance = false
            playingButton.performClick()
            compose.runOnIdle { assertEquals(mix.playbackId to false, carousel.toggles.last()) }
            compose.mainClock.advanceTimeBy(80)
            val shrinking = resumeButton.fetchSemanticsNode().boundsInRoot
            assertTrue(shrinking.width > paused.width && shrinking.width < playing.width)
            assertEquals(playing.left, shrinking.left, 0.5f)
            assertEquals(playing.height, shrinking.height, 0.5f)
            compose.onNodeWithText("Pause mix").assertDoesNotExist()

            resumeButton.performClick()
            compose.runOnIdle { assertEquals(mix.playbackId to true, carousel.toggles.last()) }
            compose.mainClock.advanceTimeByFrame()
            val reversing = playingButton.fetchSemanticsNode().boundsInRoot
            assertTrue(reversing.width > paused.width && reversing.width < playing.width)
            assertTrue(
                "Width changed from ${shrinking.width} to ${reversing.width} during reversal " +
                    "(resting widths ${paused.width} and ${playing.width})",
                abs(shrinking.width - reversing.width) <= (playing.width - paused.width) * .35f + 1f
            )
            assertEquals(playing.left, reversing.left, 0.5f)
            assertEquals(playing.height, reversing.height, 0.5f)

            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals(playing, playingButton.fetchSemanticsNode().boundsInRoot)
        }
    }

    @Test
    fun mixButtonSettlesWithAnimationsDisabled() {
        motionScale.scaleFactor = 0f
        showCarousel()
        compose.onNodeWithText("Play mix").performClick()
        val playingButton = compose.onNodeWithText("Pause mix")
        val playing = playingButton.fetchSemanticsNode().boundsInRoot

        compose.mainClock.autoAdvance = false
        playingButton.performClick()
        compose.mainClock.advanceTimeBy(64)
        val resume = compose.onNodeWithText("Resume").fetchSemanticsNode().boundsInRoot
        assertTrue(resume.width < playing.width)
        assertEquals(playing.left, resume.left, 0.5f)
        assertEquals(playing.height, resume.height, 0.5f)
        compose.mainClock.advanceTimeBy(320)
        assertEquals(resume, compose.onNodeWithText("Resume").fetchSemanticsNode().boundsInRoot)
    }

    private fun showCarousel(): Carousel {
        val carousel = Carousel()
        val active = mutableStateOf<String?>(null)
        val playing = mutableStateOf(false)
        compose.setContent {
            RexyTheme(darkTheme = carousel.dark.value) {
                val pager = rememberPagerState { carousel.mixes.size }
                SideEffect { carousel.pager = pager }
                HomeMixCarousel(
                    mixes = carousel.mixes,
                    pagerState = pager,
                    minCardHeight = 220.dp,
                    current = null,
                    onMixTrack = { _, _, _ -> },
                    activeCollectionId = active.value,
                    isPlaying = playing.value,
                    onToggleCollection = { id, _ ->
                        playing.value = active.value != id || !playing.value
                        active.value = id
                        carousel.toggles += id to playing.value
                    }
                )
            }
        }
        return carousel
    }

    private class Carousel {
        val mixes = DaySlot.entries.map { HomeMix(it, emptyList(), seed = 0L) }
        val dark = mutableStateOf(false)
        val toggles = mutableListOf<Pair<String, Boolean>>()
        lateinit var pager: PagerState
    }
}
