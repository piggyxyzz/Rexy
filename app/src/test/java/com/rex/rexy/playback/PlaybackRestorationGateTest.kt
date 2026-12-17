package com.rex.rexy.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRestorationGateTest {
    @Test fun storageRestoreWaitsForChangesAndKeepsAnEventReceivedMidLoad() {
        val restore = PlaybackRestoration()
        assertTrue(restore.start(hasMusicAccess = true))
        assertFalse(restore.complete(waitingForMusicAccess = false, waitingForStorage = true))
        assertFalse(restore.waitingForMusicAccess)
        assertFalse(restore.start(hasMusicAccess = true))

        restore.libraryChanged()
        assertTrue(restore.needsLibraryRetry)
        assertTrue(restore.start(hasMusicAccess = true))
        restore.libraryChanged()
        assertFalse(restore.start(hasMusicAccess = true))
        assertFalse(restore.complete(waitingForMusicAccess = false))
        assertTrue(restore.needsLibraryRetry)
        assertTrue(restore.start(hasMusicAccess = true))
        assertTrue(restore.complete(waitingForMusicAccess = false))
        assertFalse(restore.pending)
    }

    @Test fun libraryChangesNeverRestoreOverAnExplicitQueue() {
        val restore = PlaybackRestoration()
        assertTrue(restore.start(hasMusicAccess = true))
        assertFalse(restore.complete(waitingForMusicAccess = false, waitingForStorage = true))
        restore.libraryChanged()
        assertTrue(restore.start(hasMusicAccess = true))

        restore.supersede()
        restore.libraryChanged()
        assertFalse(restore.complete(waitingForMusicAccess = false))
        assertFalse(restore.start(hasMusicAccess = true))
    }

    @Test fun aGrantRetriesAnInterruptedRestoreOnlyOnce() {
        val restore = PlaybackRestoration()

        assertFalse(restore.start(hasMusicAccess = false))
        assertTrue(restore.start(hasMusicAccess = true))
        assertFalse(restore.start(hasMusicAccess = true))
        assertFalse(restore.complete(waitingForMusicAccess = true))

        assertTrue(restore.pending)
        assertFalse(restore.start(hasMusicAccess = false))
        assertTrue(restore.start(hasMusicAccess = true))
        assertFalse(restore.start(hasMusicAccess = true))
        assertTrue(restore.complete(waitingForMusicAccess = false))
        assertFalse(restore.pending)
        assertFalse(restore.start(hasMusicAccess = true))
        assertFalse(restore.complete(waitingForMusicAccess = false))
    }

    @Test fun aNewQueueSupersedesBothWaitingAndInFlightRestoration() {
        for (inFlight in listOf(false, true)) {
            val restore = PlaybackRestoration()
            if (inFlight) assertTrue(restore.start(hasMusicAccess = true))

            restore.supersede()

            assertFalse(restore.pending)
            assertFalse(restore.complete(waitingForMusicAccess = true))
            assertFalse(restore.complete(waitingForMusicAccess = false))
            assertFalse(restore.start(hasMusicAccess = true))
        }
    }
}
