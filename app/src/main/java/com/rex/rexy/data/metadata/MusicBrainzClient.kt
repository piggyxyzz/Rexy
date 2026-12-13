package com.rex.rexy.data.metadata

import android.os.SystemClock
import android.util.Log
import com.rex.rexy.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal class MusicBrainzClient(
    private val read: suspend (URL) -> String = MusicBrainzHttp::read
) {
    suspend fun identify(query: MetadataQuery): MusicMetadata? {
        val result = search(query)
        if (result.truncated) return null
        return matchMusicBrainz(query, result.recordings) { metadataDiagnostic(query, it) }
    }

    data class Search(val recordings: List<MusicBrainzRecording>, val truncated: Boolean)

    suspend fun search(query: MetadataQuery): Search {
        val terms = buildList {
            add("recording:${phrase(query.title)}")
            if (query.artist != null) add("artist:${phrase(query.artist)}")
            else query.album?.let { add("release:${phrase(it)}") }
            val low = (query.durationMs - 3_000).coerceAtLeast(0) / 2_000
            val high = (query.durationMs + 3_000) / 2_000
            add("qdur:[$low TO $high]")
        }
        val encoded = URLEncoder.encode(terms.joinToString(" AND "), "UTF-8")
        val json = JSONObject(read(URL("https://musicbrainz.org/ws/2/recording?fmt=json&limit=25&query=$encoded")))
        if (json.optInt("count", -1) == 0) {
            metadataDiagnostic(query, "no candidates in the title/artist/duration search")
            return Search(emptyList(), false)
        }
        val results = json.getJSONArray("recordings")
        return Search(results.objects().mapNotNull { it.recording() }.distinctBy { it.id },
            json.getInt("count") > results.length())
    }

    private fun phrase(field: String) = "\"" + field.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun JSONObject.recording(): MusicBrainzRecording? {
        val id = id() ?: return null
        val title = text("title") ?: return null
        val length = optLong("length").takeIf { it > 0 } ?: return null
        val credits = optJSONArray("artist-credit").objects()
        if (credits.isEmpty()) return null
        val ids = credits.mapNotNull { it.optJSONObject("artist")?.id() }
        if (ids.size != credits.size) return null
        val credit = credits.joinToString("") {
            (it.text("name") ?: it.optJSONObject("artist")?.text("name").orEmpty()) +
                it.optString("joinphrase")
        }.trim()
        if (credit.isEmpty()) return null
        return MusicBrainzRecording(id, title, credit, ids.distinct(), length, text("first-release-date"),
            optJSONArray("releases").objects().mapNotNull { it.release() })
    }

    private fun JSONObject.release(): MusicBrainzRelease? {
        val id = id() ?: return null
        val title = text("title") ?: return null
        val group = optJSONObject("release-group")
        return MusicBrainzRelease(id, title, group?.id(), group?.text("primary-type"),
            group?.optJSONArray("secondary-types")?.let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            }.orEmpty(), text("date"), optString("status") == "Official")
    }

    private fun JSONObject.text(key: String): String? =
        optString(key, "").trim().takeIf { !isNull(key) && it.isNotEmpty() }

    private fun JSONObject.id(): String? = text("id")?.takeIf(MUSICBRAINZ_ID::matches)
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList()
        else (0 until length()).mapNotNull(::optJSONObject)
}

internal fun metadataDiagnostic(query: MetadataQuery, outcome: String) {
    if (Log.isLoggable("RexyMetadata", Log.DEBUG)) {
        Log.d("RexyMetadata", "${query.title} | ${query.artist.orEmpty()} | ${query.durationMs}: $outcome")
    }
}

internal val MUSICBRAINZ_ID = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")

internal class MusicBrainzResponseException(val status: Int) : IOException("MusicBrainz HTTP $status")

internal class MusicBrainzBackoff(val delayMs: Long) : IOException("MusicBrainz asked Rexy to retry later")

internal object MusicBrainzHttp {
    private val contact = BuildConfig.MUSICBRAINZ_CONTACT.trim()
    val configured = runCatching { URI(contact) }.getOrNull()?.let {
        it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null
    } == true || contact.matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
    private val throttle = Mutex()
    private var nextRequestAt = 0L

    suspend fun read(url: URL): String = throttle.withLock {
        check(configured) { "Configure the MusicBrainz project contact before making requests" }
        delay((nextRequestAt - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        nextRequestAt = SystemClock.elapsedRealtime() + 1_100
        try {
            request(url)
        } catch (error: MusicBrainzBackoff) {
            nextRequestAt = SystemClock.elapsedRealtime() + error.delayMs
            throw error
        }
    }

    private suspend fun request(url: URL): String = suspendCancellableCoroutine { continuation ->
        Dispatchers.IO.dispatch(continuation.context) {
            if (!continuation.isActive) return@dispatch
            try {
                val connection = url.openConnection() as HttpURLConnection
                try {
                    continuation.invokeOnCancellation {
                        Dispatchers.IO.dispatch(continuation.context) { connection.disconnect() }
                    }
                    if (!continuation.isActive) return@dispatch
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 8_000
                    connection.readTimeout = 8_000
                    connection.setRequestProperty("User-Agent", "Rexy/${BuildConfig.VERSION_NAME} ($contact)")
                    connection.setRequestProperty("Accept", "application/json")
                    val status = connection.responseCode
                    if (status == 429 || status == 503) {
                        throw MusicBrainzBackoff(retryDelay(connection.getHeaderField("Retry-After")))
                    }
                    if (status != 200) throw MusicBrainzResponseException(status)
                    val response = connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (continuation.isActive) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > 2 * 1024 * 1024) throw IOException("MusicBrainz response too large")
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    }
                    continuation.resumeWith(Result.success(response))
                } finally {
                    connection.disconnect()
                }
            } catch (error: Exception) {
                continuation.resumeWith(Result.failure(error))
            }
        }
    }

    private fun retryDelay(header: String?): Long {
        val seconds = header?.toLongOrNull()
        if (seconds != null && seconds in 0..604_800) return (seconds * 1000).coerceAtLeast(60_000)
        val date = header?.let {
            runCatching { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).parse(it) }.getOrNull()
        }
        return date?.let { (it.time - System.currentTimeMillis()).coerceAtLeast(60_000) } ?: 60_000
    }
}
