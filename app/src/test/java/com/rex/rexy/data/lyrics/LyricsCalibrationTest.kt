package com.rex.rexy.data.lyrics

import org.junit.Assert.*
import org.junit.Test

class LyricsCalibrationTest {
    private val source = LyricsResult.Synced(listOf(
        LyricLine(10_000, "First"), LyricLine(60_000, "Middle"), LyricLine(110_000, "Last")
    ))
    private val marks = LyricsCalibration(source.fingerprint, 10_000, 22_000, 110_000, 122_000, 0)

    @Test fun largeOffsetsAndFineTuningStayIndependent() {
        val lines = source.timedLines(marks, -500, 150_000)
        assertEquals(listOf(21_500L, 71_500L, 121_500L), lines.map { it.timeMs })
        val earlier = marks.copy(firstVoiceMs = 2000, lastVoiceMs = 102_000)
        assertEquals(2000L, source.timedLines(earlier, 0, 150_000).first().timeMs)
        assertEquals(10_000L, source.lines.first().timeMs)
        assertEquals(9500L, source.timedLines(null, -500, 150_000).first().timeMs)
    }

    @Test fun driftPreviewManualEditAndExportUseTheSameTimes() {
        val drift = marks.copy(lastVoiceMs = 132_000, offsetAtMarkMs = 400)
        val corrected = source.timedLines(drift, 400, 150_000)
        assertEquals(listOf(22_000L, 77_000L, 132_000L), corrected.map { it.timeMs })
        assertEquals(77_100L, source.timedLines(drift, 500, 150_000)[1].timeMs)
        val manual = LyricsSyncDraft.from(LyricsResult.Synced(corrected)).lines()
        assertEquals(corrected, manual)
        assertEquals(corrected, LyricsRepository.parseLrc(encodeLrc(manual)))
        assertEquals(corrected, LyricsResult.Synced(manual).timedLines(drift, 0, 150_000))
    }

    @Test fun refreshedTextOrTimestampsInvalidateMarks() {
        for (middle in listOf(LyricLine(60_000, "Changed"), LyricLine(60_001, "Middle"))) {
            val refreshed = LyricsResult.Synced(listOf(source.lines.first(), middle, source.lines.last()))
            assertSame(refreshed.lines, refreshed.timedLines(marks, 0, 150_000))
        }
        assertSame(source.lines, source.timedLines(marks, 0, 120_000))
        assertSame(source.lines, source.timedLines(marks.copy(firstLineMs = 1), 0, 150_000))
    }

    @Test fun rejectsNegativeTiedAndReversedMarks() {
        assertThrows(IllegalArgumentException::class.java) { marks.copy(firstLineMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { marks.copy(lastLineMs = marks.firstLineMs) }
        assertThrows(IllegalArgumentException::class.java) { marks.copy(lastLineMs = 1) }
        assertThrows(IllegalArgumentException::class.java) { marks.copy(firstVoiceMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { marks.copy(lastVoiceMs = marks.firstVoiceMs) }
        assertThrows(IllegalArgumentException::class.java) { marks.copy(lastVoiceMs = 1) }
    }
}
