package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One favorites collection shared by Now Playing and all future save actions. */
object FavoritesStore {
    private const val PREFS_NAME = "rexy_favorites"
    private const val SONGS_KEY = "saved_songs"

    private var initialized = false

    private val _songs = MutableStateFlow<List<LocalSong>>(emptyList())
    val songs: StateFlow<List<LocalSong>> = _songs.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return

        val preferences = context.applicationContext.getSharedPreferences(
            PREFS_NAME, Context.MODE_PRIVATE
        )
        val saved = preferences.getString(SONGS_KEY, "[]") ?: "[]"
        val restored = mutableListOf<LocalSong>()

        try {
            val array = JSONArray(saved)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val uriText = item.optString("uri")
                if (uriText.isBlank() || restored.any { it.uri.toString() == uriText }) {
                    continue
                }

                restored.add(
                    LocalSong(
                        id = item.optLong("id"),
                        title = item.optString("title", "Unknown title"),
                        artist = item.optString("artist", "Unknown artist"),
                        durationMs = item.optLong("durationMs"),
                        uri = Uri.parse(uriText)
                    )
                )
            }
        } catch (_: JSONException) {
            // A corrupt saved list should not stop the app from opening.
        }

        _songs.value = restored
        initialized = true
    }

    @Synchronized
    fun toggle(context: Context, song: LocalSong) {
        initialize(context)

        val current = _songs.value
        val updated = if (current.any { it.uri == song.uri }) {
            current.filterNot { it.uri == song.uri }
        } else {
            listOf(song) + current
        }
        _songs.value = updated

        val array = JSONArray()
        updated.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("artist", item.artist)
                put("durationMs", item.durationMs)
                put("uri", item.uri.toString())
            })
        }

        context.applicationContext.getSharedPreferences(
            PREFS_NAME, Context.MODE_PRIVATE
        ).edit().putString(SONGS_KEY, array.toString()).apply()
    }
}
