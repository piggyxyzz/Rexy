package com.rex.rexy.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongKeyTest {

    private fun key(
        title: String = "Karma Police",
        artist: String = "Radiohead",
        album: String = "OK Computer",
        durationMs: Long = 263_000L
    ) = SongKey.of(title, artist, album, durationMs)

    @Test
    fun keyIsFixedLengthHex() {
        assertEquals("5c947c956bd690fcd969a3c8", key())
        assertTrue(key().matches(Regex("[0-9a-f]{24}")))
    }

    @Test
    fun ignoresCaseAndWhitespace() {
        assertEquals(
            key(),
            key(title = "  karma   POLICE ", artist = "RADIOHEAD")
        )
    }

    @Test
    fun ignoresUnicodeComposition() {
        val composed = key(title = "Caf\u00e9")
        val decomposed = key(title = "Cafe\u0301")
        assertEquals(composed, decomposed)
    }

    @Test
    fun durationIsRoundedToTheSecond() {
        assertEquals(key(durationMs = 263_000L), key(durationMs = 263_400L))
        assertNotEquals(key(durationMs = 263_000L), key(durationMs = 265_000L))
    }

    @Test
    fun differentTagsGiveDifferentKeys() {
        assertNotEquals(key(), key(album = "Pablo Honey"))
        assertNotEquals(key(), key(artist = "Thom Yorke"))
        assertNotEquals(key(), key(title = "No Surprises"))
    }

    @Test
    fun fieldBoundariesDoNotBlur() {
        // "ab" + "c" must not equal "a" + "bc".
        assertNotEquals(
            SongKey.of("ab", "c", "x", 1_000L),
            SongKey.of("a", "bc", "x", 1_000L)
        )
    }
}
