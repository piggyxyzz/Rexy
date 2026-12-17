package com.rex.rexy.ui.player

import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.LyricsSyncDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricShareSelectionTest {
    @Test
    fun fillsTheRangeBetweenTapsAndCapsItAtFour() {
        assertEquals(2..5, adjustLyricShareSelection(2..2, 5))
        assertEquals(2..5, adjustLyricShareSelection(5..5, 2))
        assertEquals(6..6, adjustLyricShareSelection(2..5, 6))
        assertEquals(0..0, adjustLyricShareSelection(2..5, 0))
    }

    @Test
    fun removesAnEdgeWithoutCreatingAnEmptyRangeOrHole() {
        assertEquals(3..5, adjustLyricShareSelection(2..5, 2))
        assertEquals(2..4, adjustLyricShareSelection(2..5, 5))
        assertEquals(2..5, adjustLyricShareSelection(2..5, 3))
        assertEquals(2..2, adjustLyricShareSelection(2..2, 2))
    }

    @Test
    fun synchronizationPreservesLocalSourceAndNeverGrantsItToProviderText() {
        val provider = LyricsResult.Plain("Provider lyric")
        val local = LyricsResult.Synced(listOf(LyricLine(1_000, "Local lyric")), fromLocalFile = true)
        assertFalse(LyricsSyncDraft.from(provider).mark(0, 2_000, 3_000).fromLocalFile)
        assertTrue(LyricsSyncDraft.from(local).mark(0, 2_000, 3_000).fromLocalFile)
    }
}
