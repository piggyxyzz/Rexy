package com.rex.rexy.data.artist

import com.rex.rexy.BuildConfig
import java.net.HttpURLConnection
import java.net.URI
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class WikimediaArtistClientTest {
    private val wikidata = URI("https://www.wikidata.org/w/api.php")
    private val commons = URI("https://commons.wikimedia.org/w/api.php")
    private var now = 10_000L
    private var opened = 0

    private fun http(vararg responses: FakeConnection) =
        WikimediaHttp(elapsedMs = { now }) { responses[opened++] }

    @Test fun identifiesTheCurrentBuildOnApiAndPortraitRequests() = runBlocking {
        for (uri in listOf(
            wikidata, commons,
            URI("https://thumb.wikimedia.org/wikipedia/commons/thumb/fixture.jpg"),
            URI("https://upload.wikimedia.org/wikipedia/commons/fixture.jpg")
        )) {
            val connection = FakeConnection(200)
            val client = WikimediaHttp(elapsedMs = { now }) { connection }
            assertArrayEquals(connection.body, client.read(uri, 1024) { true })
            assertEquals(
                "Rexy/${BuildConfig.VERSION_NAME} (https://github.com/piggyxyzz/Rexy)",
                connection.getRequestProperty("User-Agent")
            )
            assertFalse(connection.instanceFollowRedirects)
        }
    }

    @Test fun rateLimitLongerThanOneDayIsRespectedAcrossHosts() = runBlocking {
        val client = http(FakeConnection(429, " 90000 "), FakeConnection(200))
        expectBackoff(client, wikidata)
        now += 89_999_999
        expectBackoff(client, commons)
        assertEquals(1, opened)
        now++
        client.read(commons, 1024) { true }
        assertEquals(2, opened)
    }

    @Test fun overloadDateUsesTheServerClockEvenWhenDeviceTimeDiffers() = runBlocking {
        val busy = FakeConnection(503, "Wed, 03 Jan 2024 00:00:00 GMT", "Mon, 01 Jan 2024 00:00:00 GMT")
        val client = http(busy, FakeConnection(200))
        expectBackoff(client, commons)
        now += 172_799_999
        expectBackoff(client, wikidata)
        now++
        client.read(wikidata, 1024) { true }
        assertEquals(2, opened)
    }

    @Test fun maxlagPauseCannotShortenTheHttpRetryAfter() = runBlocking {
        val lag = FakeConnection(200, "120", body = """{"error":{"code":"maxlag"}}""".encodeToByteArray())
        val client = http(lag, FakeConnection(200))
        assertArrayEquals(lag.body, client.read(wikidata, 1024) { true })
        client.pause(60.seconds)
        now += 60_000
        expectBackoff(client, commons)
        now += 60_000
        client.read(commons, 1024) { true }
        assertEquals(2, opened)
    }

    @Test fun missingOrInvalidRetryAfterKeepsTheOneMinuteFallback() = runBlocking {
        val client = http(FakeConnection(429), FakeConnection(503, "invalid"), FakeConnection(200))
        repeat(2) {
            expectBackoff(client, wikidata)
            now += 59_999
            expectBackoff(client, commons)
            now++
        }
        client.read(commons, 1024) { true }
        assertEquals(3, opened)
    }

    private suspend fun expectBackoff(client: WikimediaHttp, uri: URI) {
        try {
            client.read(uri, 1024) { true }
            fail("Expected a Wikimedia pause")
        } catch (_: WikimediaBackoff) {
        }
    }

    private inner class FakeConnection(
        private val status: Int,
        private val retryAfter: String? = null,
        private val date: String? = null,
        val body: ByteArray = "{}".encodeToByteArray()
    ) : HttpURLConnection(wikidata.toURL()) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = when (name) {
            "Retry-After" -> retryAfter
            "Date" -> date
            else -> null
        }
        override fun getInputStream() = body.inputStream()
    }
}
