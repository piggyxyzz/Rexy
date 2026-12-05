
package com.rex.rexy.data.lyrics

import android.content.Context
import android.net.Uri
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToLong

data class LyricLine(
    val timeMs: Long,
    val text: String
)

sealed interface LyricsResult {

    data object Loading : LyricsResult

    data object ManualFetchRequired : LyricsResult

    data class Synced(
        val lines: List<LyricLine>
    ) : LyricsResult

    data class Plain(
        val text: String
    ) : LyricsResult

    data class Unavailable(
        val message: String
    ) : LyricsResult
}

object LyricsRepository {
    data class SavedLyricsEntry(
        val songUri: String,
        val title: String,
        val artist: String,
        val isSynced: Boolean,
        val sizeBytes: Long,
        val cacheKeys: List<String>
    )

    private const val PREFS = "rexy_lyrics"
    suspend fun savedEntries(
        context: Context
    ): List<SavedLyricsEntry> = withContext(Dispatchers.IO) {

        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        prefs.all.mapNotNull { (key, value) ->
            val raw = value as? String
                ?: return@mapNotNull null

            try {
                val json = JSONObject(raw)
                val result = decode(json)

                if (
                    result !is LyricsResult.Synced &&
                    result !is LyricsResult.Plain
                ) {
                    return@mapNotNull null
                }

                val metadata = key
                    .substringAfter("|")
                    .substringBeforeLast("|")

                SavedLyricsEntry(
                    songUri = key.substringBefore("|"),
                    title = json.optString(
                        "trackName",
                        metadata.substringBefore("|")
                    ),
                    artist = json.optString(
                        "artistName",
                        metadata.substringAfter("|", "Unknown artist")
                    ),
                    isSynced = result is LyricsResult.Synced,
                    sizeBytes = raw.toByteArray(
                        Charsets.UTF_8
                    ).size.toLong(),
                    cacheKeys = listOf(key)
                )
            } catch (_: Exception) {
                null
            }
        }.groupBy { it.songUri }
            .values
            .map { entries ->
                val preferred = entries.firstOrNull {
                    it.isSynced
                } ?: entries.first()

                preferred.copy(
                    sizeBytes = entries.sumOf {
                        it.sizeBytes
                    },
                    cacheKeys = entries.flatMap {
                        it.cacheKeys
                    }
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    suspend fun deleteSavedLyrics(
        context: Context,
        entry: SavedLyricsEntry
    ) = withContext(Dispatchers.IO) {
        val editor = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).edit()

        entry.cacheKeys.forEach { key ->
            editor.remove(key)
        }

        editor.apply()
    }

    suspend fun clearSavedLyrics(
        context: Context
    ) = withContext(Dispatchers.IO) {
        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).edit().clear().apply()
    }

    private val timestamp = Regex(
        """\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]"""
    )

    private val offsetPattern = Regex(
        """\[offset:([+-]?\d+)]""",
        RegexOption.IGNORE_CASE
    )

    fun parseLrc(lrc: String): List<LyricLine> {
        val offset = offsetPattern.find(lrc)
            ?.groupValues?.get(1)
            ?.toLongOrNull() ?: 0L

        return lrc.lineSequence()
            .flatMap { line ->
                val matches = timestamp.findAll(line).toList()
                val text = timestamp.replace(line, "").trim()

                matches.asSequence().map { match ->
                    val minutes = match.groupValues[1].toLong()
                    val seconds = match.groupValues[2].toLong()

                    val milliseconds = match.groupValues[3]
                        .padEnd(3, '0')
                        .take(3)
                        .toLongOrNull() ?: 0L

                    LyricLine(
                        timeMs = (
                                minutes * 60_000L +
                                        seconds * 1_000L +
                                        milliseconds - offset
                                ).coerceAtLeast(0L),
                        text = text
                    )
                }
            }
            .distinct()
            .sortedBy { it.timeMs }
            .toList()
    }

    private fun decode(json: JSONObject): LyricsResult {
        if (json.optBoolean("instrumental")) {
            return LyricsResult.Unavailable(
                "This track is instrumental."
            )
        }

        val synced = if (json.isNull("syncedLyrics")) {
            ""
        } else {
            json.optString("syncedLyrics")
        }

        val lines = parseLrc(synced)

        if (lines.any { it.text.isNotBlank() }) {
            return LyricsResult.Synced(lines)
        }

        val plain = if (json.isNull("plainLyrics")) {
            ""
        } else {
            json.optString("plainLyrics")
        }

        if (plain.isNotBlank()) {
            return LyricsResult.Plain(plain)
        }

        return LyricsResult.Unavailable(
            "No lyrics available for this song."
        )
    }

    suspend fun load(
        context: Context,
        song: LocalSong,
        durationMs: Long,
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = true
    ): LyricsResult = withContext(Dispatchers.IO) {

        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val cacheKey =
            "${song.uri}|${song.title}|${song.artist}|$durationMs"

        prefs.getString(cacheKey, null)
            ?.takeUnless { forceRefresh }
            ?.let { cached ->
            try {
                return@withContext decode(JSONObject(cached))
            } catch (_: Exception) {
                prefs.edit().remove(cacheKey).apply()
            }
        }

        // Cached lyrics are available in both fetching modes.
        if (!allowNetwork) {
            return@withContext LyricsResult.ManualFetchRequired
        }

        val request = Uri.parse(
            "https://lrclib.net/api/get"
        ).buildUpon()
            .appendQueryParameter("track_name", song.title)
            .appendQueryParameter("artist_name", song.artist)
            .apply {
                if (song.album != "Unknown album") {
                    appendQueryParameter("album_name", song.album)
                }

                if (durationMs > 0L) {
                    appendQueryParameter(
                        "duration",
                        (durationMs / 1000.0)
                            .roundToLong()
                            .toString()
                    )
                }
            }
            .build()

        var connection: HttpURLConnection? = null

        try {
            val http = URL(request.toString())
                .openConnection() as HttpURLConnection

            connection = http

            http.requestMethod = "GET"
            http.connectTimeout = 8_000
            http.readTimeout = 8_000
            http.setRequestProperty(
                "User-Agent",
                "Rexy/0.1 (Android music player)"
            )
            http.setRequestProperty(
                "Accept",
                "application/json"
            )

            when (http.responseCode) {
                200 -> {
                    val body = http.inputStream
                        .bufferedReader()
                        .use { it.readText() }

                    val result = decode(JSONObject(body))

                    if (
                        result is LyricsResult.Synced ||
                        result is LyricsResult.Plain
                    ) {
                        prefs.edit()
                            .putString(cacheKey, body)
                            .apply()
                    }

                    result
                }

                404 -> LyricsResult.Unavailable(
                    "No matching lyrics found."
                )

                429 -> LyricsResult.Unavailable(
                    "Too many requests. Try again later."
                )

                else -> LyricsResult.Unavailable(
                    "Lyrics service is unavailable."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e(
                "RexyLyrics",
                "Lyrics request failed",
                e
            )

            LyricsResult.Unavailable(
                when (e) {
                    is java.net.UnknownHostException ->
                        "Couldn't reach the lyrics service. Check your internet connection."

                    is java.net.SocketTimeoutException ->
                        "The lyrics service took too long to respond."

                    is java.io.IOException ->
                        "Couldn't connect to the lyrics service."

                    else ->
                        "Couldn't load lyrics. Please try again."
                }
            )
        } finally {
            connection?.disconnect()
        }
    }
}
