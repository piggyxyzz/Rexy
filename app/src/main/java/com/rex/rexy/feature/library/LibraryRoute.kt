package com.rex.rexy.feature.library

import androidx.compose.runtime.saveable.listSaver

internal data class LibraryRoute(val page: String = "overview", val collection: String = "") {
    val isRoot: Boolean get() = page == "overview"
    val stateKey: String get() = "$page:$collection"
    val parent: LibraryRoute
        get() = LibraryRoute(when (page) {
            "albumTracks" -> "albums"
            "artistTracks" -> "artists"
            "playlistTracks" -> "playlists"
            else -> "overview"
        })

    val isCollection: Boolean get() = parent.page != "overview"
    val depth: Int get() = if (isRoot) 0 else if (isCollection) 2 else 1

    companion object {
        val Saver = listSaver(
            save = { route: LibraryRoute -> listOf(route.page, route.collection) },
            restore = { LibraryRoute(it[0], it[1]) }
        )
    }
}
