package com.rex.rexy.data.lyrics

import android.os.SystemClock
import com.rex.rexy.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class LrclibResponse(val status: Int, val body: String? = null)

internal class LrclibClient(
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    private data class Cooldown(val until: Duration, val status: Int)

    private val mutex = Mutex()
    private var cooldown: Cooldown? = null
    private var nextRequestAt = 0L

    suspend fun get(url: URL): LrclibResponse = mutex.withLock {
        currentCoroutineContext().ensureActive()
        val now = elapsedMs()
        cooldown?.let {
            if (now.milliseconds < it.until) return@withLock LrclibResponse(it.status)
        }

        // Only the short gap between ordinary requests should suspend a lookup.
        delay(nextRequestAt - now)
        currentCoroutineContext().ensureActive()
        val http = openConnection(url)
        try {
            http.requestMethod = "GET"
            http.instanceFollowRedirects = false
            http.connectTimeout = 8_000
            http.readTimeout = 8_000
            http.setRequestProperty(
                "User-Agent",
                "Rexy/${BuildConfig.VERSION_NAME} (https://github.com/piggyxyzz/Rexy)"
            )
            http.setRequestProperty("Accept", "application/json")
            readResponse(http)
        } finally {
            http.disconnect()
            nextRequestAt = elapsedMs() + 200
        }
    }

    private suspend fun readResponse(http: HttpURLConnection): LrclibResponse =
        suspendCancellableCoroutine { continuation ->
            // The caller is on IO. Keep the mutex until the read exits, even if cancelled.
            continuation.invokeOnCancellation {
                Dispatchers.IO.dispatch(continuation.context) { http.disconnect() }
            }
            continuation.resumeWith(runCatching {
                continuation.context.ensureActive()
                val status = http.responseCode
                if (status == 429 || status == 503) {
                    val wait = http.retryDelay(status)
                    val jitter = wait * Random.nextDouble(0.05, 0.2)
                    cooldown = Cooldown(elapsedMs().milliseconds + wait + jitter, status)
                }
                val body = if (status == HttpURLConnection.HTTP_OK) {
                    continuation.context.ensureActive()
                    http.inputStream.use { input ->
                        input.readBoundedLyrics { continuation.context.ensureActive() }.toString(Charsets.UTF_8)
                    }
                } else null
                LrclibResponse(status, body)
            })
        }

    private fun HttpURLConnection.retryDelay(status: Int): Duration {
        val seconds = getHeaderField("Retry-After")?.trim()?.toLongOrNull()
        if (seconds != null && seconds >= 0) return seconds.seconds

        val retryAt = getHeaderFieldDate("Retry-After", -1L)
        if (retryAt >= 0) {
            val serverTime = getHeaderFieldDate("Date", System.currentTimeMillis())
            return (retryAt - serverTime).coerceAtLeast(0).milliseconds
        }
        return if (status == 429) 60.seconds else 1.seconds
    }
}
