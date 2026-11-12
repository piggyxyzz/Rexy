
package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject


object ListeningHistoryStore {

    private const val PREFS_NAME = "rexy_listening_history"
    private const val HISTORY_KEY = "recent_songs"
    private const val MAX_ITEMS = 20

    private var initialized = false

    private val _songs = MutableStateFlow<List<LocalSong>>(
        emptyList()
    )

    val songs: StateFlow<List<LocalSong>> =
        _songs.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return

        val prefs = context.applicationContext
            .getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )

        val saved = prefs.getString(
            HISTORY_KEY,
            "[]"
        ) ?: "[]"

        val restored = mutableListOf<LocalSong>()

        try {
            val array = JSONArray(saved)

            for (i in 0 until minOf(array.length(), MAX_ITEMS)) {
                val item = array.optJSONObject(i) ?: continue
                val uri = item.optString("uri")

                if (uri.isBlank()) continue

                restored.add(
                    LocalSong(
                        id = item.optLong("id"),
                        title = item.optString(
                            "title",
                            "Unknown title"
                        ),
                        artist = item.optString(
                            "artist",
                            "Unknown artist"
                        ),
                        durationMs = item.optLong(
                            "durationMs"
                        ),
                        uri = Uri.parse(uri)
                    )
                )
            }
        } catch (_: JSONException) {
            // Ignore malformed stored history.
        }

        _songs.value = restored
        initialized = true
    }

    @Synchronized
    fun record(context: Context, song: LocalSong) {
        initialize(context)

        // Bring the current song to the front.
        // Do not store duplicate entries for the same URI.
        val updated = (
                listOf(song) +
                        _songs.value.filterNot { it.uri == song.uri }
                ).take(MAX_ITEMS)

        if (updated == _songs.value) return

        _songs.value = updated

        val array = JSONArray()

        updated.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("durationMs", item.durationMs)
                    put("uri", item.uri.toString())
                }
            )
        }

        context.applicationContext
            .getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )
            .edit()
            .putString(HISTORY_KEY, array.toString())
            .apply()
    }
}
