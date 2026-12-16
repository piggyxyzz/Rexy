package com.rex.rexy.data.lyrics

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LyricsInputLimitsTest {
    @Test fun boundedReaderAcceptsTheLimitAndRejectsTheNextByte() {
        val limit = ByteArray(MAX_LYRICS_PAYLOAD_CHARS) { 1 }
        assertArrayEquals(limit, ByteArrayInputStream(limit).readBoundedLyrics())
        assertThrows(IllegalArgumentException::class.java) {
            ByteArrayInputStream(limit + byteArrayOf(1)).readBoundedLyrics()
        }
    }

    @Test fun decodesUnicodeTextAndRejectsMalformedUtf8() {
        assertEquals("पहिलो", decodeLyricFile("\uFEFFपहिलो".toByteArray()))
        assertEquals("पहिलो", decodeLyricFile("\uFEFFपहिलो".toByteArray(Charsets.UTF_16LE)))
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            decodeLyricFile(byteArrayOf(0xff.toByte()))
        }
    }

    @Test fun timestampOverflowCannotBreakUsableLrcLines() {
        val parsed = LyricsRepository.parseLrc("[99999999999999999999:00]Invalid\n[00:01.001]Valid")
        assertEquals(listOf(LyricLine(1001L, "Valid")), parsed)
    }
}
