
package com.rex.rexy.data.local

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

object ListeningHistoryStore {

    val songs: StateFlow<List<LocalSong>> =
        MusicCollections.history

    fun initialize(context: Context) {
        MusicCollections.initialize(context)
    }

    fun record(
        context: Context,
        song: LocalSong
    ) {
        MusicCollections.recordHistory(context, song)
    }
}
