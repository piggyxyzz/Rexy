package com.rex.rexy.ui.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MusicLibraryReadTest {
    @Test fun aTransientReadFailureRecoversWithoutAnotherLibraryEvent() = runBlocking<Unit> {
        var reads = 0
        var failures = 0
        val result = readMusicLibraryWithRetry({ true }, { failures++ }) {
            if (++reads == 1) error("MediaStore unavailable")
            listOf("Current library")
        }

        assertEquals(listOf("Current library"), requireNotNull(result).getOrThrow())
        assertEquals(2, reads)
        assertEquals(1, failures)
    }

    @Test fun persistentFailureStopsAfterThreeAttemptsAndANewRequestCanRecover() = runBlocking<Unit> {
        val unavailable = IllegalStateException("MediaStore unavailable")
        var reads = 0
        val failed = readMusicLibraryWithRetry({ true }, {}) {
            reads++
            throw unavailable
        }

        assertSame(unavailable, requireNotNull(failed).exceptionOrNull())
        assertEquals(3, reads)
        val recovered = readMusicLibraryWithRetry({ true }, {}) { listOf("Recovered library") }
        assertEquals(listOf("Recovered library"), requireNotNull(recovered).getOrThrow())
    }

    @Test fun supersededRequestsDoNotRetryOrPublishAnEarlierResult() = runBlocking<Unit> {
        var current = true
        var reads = 0
        val failed = readMusicLibraryWithRetry({ current }, { current = false }) {
            reads++
            error("MediaStore unavailable")
        }
        assertNull(failed)
        assertEquals(1, reads)

        current = true
        val obsolete = readMusicLibraryWithRetry({ current }, {}) {
            current = false
            listOf("Earlier library")
        }
        assertNull(obsolete)
    }

    @Test fun coroutineCancellationDoesNotCountAsAReadFailure() = runBlocking<Unit> {
        val cancellation = CancellationException()
        var failures = 0
        val result = runCatching {
            readMusicLibraryWithRetry({ true }, { failures++ }) { throw cancellation }
        }
        assertSame(cancellation, result.exceptionOrNull())
        assertEquals(0, failures)
    }
}
