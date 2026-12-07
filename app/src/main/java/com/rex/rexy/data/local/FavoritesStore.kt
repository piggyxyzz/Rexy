package com.rex.rexy.data.local

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

object FavoritesStore {

    val songs: StateFlow<List<LocalSong>> =
        MusicCollections.favorites

    val favoriteUris = MusicCollections.favoriteUris

    fun updateLibrary(context: Context, songs: List<LocalSong>) {
        MusicCollections.updateLibrary(context, songs)
    }

    fun initialize(context: Context) {
        MusicCollections.initialize(context)
    }

    fun toggle(
        context: Context,
        song: LocalSong
    ) {
        MusicCollections.toggleFavorite(context, song)
    }
}
