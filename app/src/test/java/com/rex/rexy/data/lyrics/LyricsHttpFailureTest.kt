package com.rex.rexy.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsHttpFailureTest {
    @Test
    fun distinguishesMissingLyricsFromRetryableHttpFailures() {
        assertEquals(LyricsFailure.NoMatch, lyricsHttpFailure(404))
        assertEquals(LyricsFailure.Timeout, lyricsHttpFailure(408))
        assertEquals(LyricsFailure.Timeout, lyricsHttpFailure(504))
        assertEquals(LyricsFailure.RateLimited, lyricsHttpFailure(429))
        assertEquals(LyricsFailure.ServiceUnavailable, lyricsHttpFailure(503))
    }
}
