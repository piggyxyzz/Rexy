package com.rex.rexy.data.lyrics

import com.rex.rexy.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrclibClientTest {
    private val url = URL("https://lrclib.net/api/get?track_name=First")
    private val other = URL("https://lrclib.net/api/get?track_name=Second")
    private var now = 10_000L
    private var opened = 0

    private fun client(vararg responses: FakeConnection) =
        LrclibClient(elapsedMs = { now }) { responses[opened++] }

    @Test fun identifiesTheCurrentBuildAndReadsTheSuccessfulResponse() = runBlocking {
        val http = FakeConnection(200)
        assertEquals(LrclibResponse(200, "{}"), client(http).get(url))
        assertEquals(
            "Rexy/${BuildConfig.VERSION_NAME} (https://github.com/piggyxyzz/Rexy)",
            http.getRequestProperty("User-Agent")
        )
        assertEquals("application/json", http.getRequestProperty("Accept"))
        assertEquals("GET", http.requestMethod)
        assertFalse(http.instanceFollowRedirects)
        assertEquals(0L, http.disconnected.count)
    }

    @Test fun rateLimitAppliesAcrossTracksUntilTheDelayAndJitterExpire() = runBlocking {
        val limited = FakeConnection(429, " 2 ")
        val client = client(limited, FakeConnection(200))
        assertEquals(LrclibResponse(429), client.get(url))
        assertEquals(0L, limited.disconnected.count)
        assertEquals(429, client.get(other).status)
        now += 2_000
        assertEquals(429, client.get(url).status)
        assertEquals(1, opened)
        now += 400
        assertEquals(200, client.get(other).status)
        assertEquals(2, opened)
    }

    @Test fun serviceOverloadUsesHttpDateRelativeToTheServerClock() = runBlocking {
        val busy = FakeConnection(503, "Fri, 01 Jan 2027 00:00:05 GMT", "Fri, 01 Jan 2027 00:00:00 GMT")
        val client = client(busy, FakeConnection(200))
        assertEquals(503, client.get(url).status)
        now += 4_999
        assertEquals(503, client.get(other).status)
        assertEquals(1, opened)
        now += 1_001
        assertEquals(200, client.get(url).status)
    }

    @Test fun missingOrMalformedHeadersUseFiniteFallbacks() = runBlocking {
        val client = client(FakeConnection(429), FakeConnection(503, "invalid"), FakeConnection(200))
        assertEquals(429, client.get(url).status)
        now += 59_999
        assertEquals(429, client.get(url).status)
        now += 12_001
        assertEquals(503, client.get(url).status)
        now += 999
        assertEquals(503, client.get(url).status)
        now += 201
        assertEquals(200, client.get(url).status)
        assertEquals(3, opened)
    }

    @Test fun anOrdinaryMissOnlySpacesRequestsAndWaitingIsCancellable() = runBlocking {
        val client = client(FakeConnection(404), FakeConnection(200))
        assertEquals(404, client.get(url).status)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { client.get(other) }
        waiting.cancelAndJoin()
        assertTrue(waiting.isCancelled)
        assertEquals(1, opened)
        now += 200
        assertEquals(200, client.get(other).status)
    }

    @Test fun queuedLookupRespectsCooldownFromTheActiveRequest() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = client(FakeConnection(429, "10") {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        })
        val first = async(Dispatchers.IO) { client.get(url) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        val second = async(start = CoroutineStart.UNDISPATCHED) { client.get(other) }
        release.countDown()
        assertEquals(429, first.await().status)
        assertEquals(429, second.await().status)
        assertEquals(1, opened)
    }

    @Test fun cancellingAnActiveLookupDisconnectsAndReleasesTheNextLookup() = runBlocking {
        val entered = CountDownLatch(1)
        val blocked = FakeConnection(200) {
            entered.countDown()
            check(disconnected.await(5, TimeUnit.SECONDS))
        }
        val client = client(blocked, FakeConnection(200))
        val first = async(Dispatchers.IO) { client.get(url) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        withTimeout(3_000) { first.cancelAndJoin() }
        assertFalse(blocked.bodyRequested)
        now += 200
        assertEquals(200, client.get(other).status)
    }

    private inner class FakeConnection(
        private val status: Int,
        private val retryAfter: String? = null,
        private val date: String? = null,
        private val onResponse: FakeConnection.() -> Unit = {}
    ) : HttpURLConnection(this@LrclibClientTest.url) {
        val disconnected = CountDownLatch(1)
        var bodyRequested = false

        override fun connect() = Unit
        override fun disconnect() = disconnected.countDown()
        override fun usingProxy() = false
        override fun getResponseCode(): Int {
            onResponse()
            return status
        }
        override fun getHeaderField(name: String?) = when (name) {
            "Retry-After" -> retryAfter
            "Date" -> date
            else -> null
        }
        override fun getInputStream() = "{}".byteInputStream().also {
            check(status == 200)
            bodyRequested = true
        }
    }
}
