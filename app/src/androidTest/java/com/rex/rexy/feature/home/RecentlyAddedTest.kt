package com.rex.rexy.feature.home

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rex.rexy.data.local.LocalSong
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentlyAddedTest {
    @Test
    fun selectsTheFiveNewestSongsAndReflectsLibraryChanges() {
        fun song(id: Long, dateAddedSeconds: Long) = LocalSong(
            id, "Track $id", "Fixture artist", 1000L,
            Uri.parse("content://media/external/audio/media/$id"),
            dateAddedSeconds = dateAddedSeconds
        )

        val library = listOf(song(1, 60), song(2, 35), song(3, 50), song(4, 60), song(5, 0), song(6, 40))
        assertEquals(listOf(4L, 1L, 3L, 6L, 2L), library.recentlyAddedSongs().map { it.id })
        assertEquals(
            listOf(7L, 1L, 3L, 6L, 2L),
            (library.filterNot { it.id == 4L } + song(7, 70)).recentlyAddedSongs().map { it.id }
        )
        assertEquals(emptyList<LocalSong>(), emptyList<LocalSong>().recentlyAddedSongs())
    }
}
