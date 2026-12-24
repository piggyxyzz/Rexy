package com.rex.rexy.ui.navigation

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RexyBottomChromeTest {
    @Test
    fun compactPlayerSitsTenDpAboveTheNavigationPill() {
        assertEquals(10.dp, RexyBottomChrome.miniPlayerOffset(true) - RexyBottomChrome.navigationFootprint)
    }

    @Test
    fun hidingBothControlsLeavesOnlyTheSystemInset() {
        assertEquals(24.dp, RexyBottomChrome.contentClearance(24.dp, 0f, 0f))
    }

    @Test
    fun clearanceTracksTheRenderedPlayerAsNavigationHides() {
        for (navigation in listOf(0f, 0.4f, 1f)) {
            val clearance = RexyBottomChrome.contentClearance(24.dp, navigation, 1f)
            assertEquals(
                24.dp + RexyBottomChrome.miniPlayerOffset(navigation) +
                    RexyBottomChrome.miniPlayerHeight + RexyBottomChrome.contentGap,
                clearance
            )
        }
    }

    @Test
    fun addingThePlayerPreservesNavigationClearanceAndInterpolatesToThePlayerTop() {
        val inset = 24.dp
        val hidden = RexyBottomChrome.contentClearance(inset, 1f, 0f)
        val halfway = RexyBottomChrome.contentClearance(inset, 1f, 0.5f)
        val shown = RexyBottomChrome.contentClearance(inset, 1f, 1f)
        assertEquals(inset + RexyBottomChrome.navigationFootprint + RexyBottomChrome.contentGap, hidden)
        assertEquals((hidden.value + shown.value) / 2, halfway.value, 0.01f)
        assertTrue(hidden < halfway && halfway < shown)
    }
}
