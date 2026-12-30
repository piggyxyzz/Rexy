package com.rex.rexy.data.local

import android.net.Uri

/** Built on the library worker. A display-metadata update gets its own URI index. */
internal class IndexedLibrary(private val songs: List<LocalSong>) : AbstractList<LocalSong>(), RandomAccess {
    val byUri = songs.associateBy { it.uri }

    fun withSavedTags(updated: LocalSong): IndexedLibrary {
        val path = updated.mediaPath ?: return this
        if (songs.none { it.mediaPath == path && it != updated }) return this
        return IndexedLibrary(songs.map { if (it.mediaPath == path) updated else it })
    }

    override val size get() = songs.size
    override fun get(index: Int) = songs[index]
}

internal fun List<LocalSong>.songsByUri(): Map<Uri, LocalSong> =
    if (this is IndexedLibrary) byUri else associateBy { it.uri }
