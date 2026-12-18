package com.rex.rexy.data.local

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

class ArtworkCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun sizesUsePixelTiersAndDownsampleWithoutDroppingBelowTarget() {
        assertEquals(128, artworkTier(96))
        assertEquals(256, artworkTier(132))
        assertEquals(512, artworkTier(450))
        assertEquals(768, artworkTier(744))
        assertEquals(1536, artworkTier(2000))
        assertEquals(8, artworkSampleSize(1600, 128))
        assertEquals(1, artworkSampleSize(190, 128))
    }

    @Test fun diskReopensEvictsLeastRecentlyUsedAndDropsBadFiles() {
        val directory = folder.newFolder()
        val cache = ArtworkDiskCache(directory, limitBytes = 8, entryLimit = 2)
        cache.write("one") { it.write(byteArrayOf(1, 2, 3, 4)); true }
        cache.write("two") { it.write(byteArrayOf(5, 6, 7, 8)); true }
        assertEquals(4, cache.read("one") { it.readBytes().size })
        cache.write("three") { it.write(byteArrayOf(9, 10, 11, 12)); true }
        val reopened = ArtworkDiskCache(directory, 8, 2)
        assertNull(reopened.read("two") { it.length() })
        assertEquals(4L, reopened.read("one") { it.length() })
        assertNull(reopened.read<String>("three") { null })
        assertEquals(4L, reopened.sizeBytes())
        reopened.write("partial") { it.write(1); false }
        assertNull(reopened.read("partial") { it.length() })
    }

    @Test fun readsCanPassAnEncoderAndClearingRejectsItsPendingFile() {
        val directory = folder.newFolder()
        val cache = ArtworkDiskCache(directory, limitBytes = 16)
        cache.write("existing") { it.write(1); true }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val pending = workers.submit {
                cache.write("pending") {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    it.write(2)
                    true
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val cleared = workers.submit {
                assertEquals(1L, cache.read("existing") { it.length() })
                cache.clear()
            }
            cleared.get(2, TimeUnit.SECONDS)
            release.countDown()
            pending.get(5, TimeUnit.SECONDS)
            assertEquals(0L, cache.sizeBytes())
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
    }

    @Test fun lastConsumerCancelsObsoleteWork() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val entered = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val flights = ArtworkFlights<String, Int>(scope) {}
            val consumer = async {
                flights.load("cover") {
                    entered.complete(Unit)
                    try {
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                }
            }
            withTimeout(3000) { entered.await() }
            consumer.cancel()
            withTimeout(3000) { stopped.await() }
            assertEquals(9, flights.load("cover") { 9 })
        } finally {
            scope.cancel()
        }
    }

    @Test fun consumersShareWorkEvenIfFirstConsumerCancels() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val entered = CompletableDeferred<Unit>()
            val shared = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val flights = ArtworkFlights<String, Int>(scope) { shared.complete(Unit) }
            val first = async {
                flights.load("cover") {
                    entered.complete(Unit)
                    release.await()
                    7
                }
            }
            withTimeout(3000) { entered.await() }
            val second = async { flights.load("cover") { error("Duplicate work") } }
            withTimeout(3000) { shared.await() }
            first.cancel()
            release.complete(Unit)
            assertEquals(7, withTimeout(3000) { second.await() })
        } finally {
            scope.cancel()
        }
    }
}
