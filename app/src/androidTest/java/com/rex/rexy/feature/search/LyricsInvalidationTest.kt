package com.rex.rexy.feature.search

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.LyricsSourceChoice
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.lyrics.LyricsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsInvalidationTest {
    @Test fun draftsDoNotRebuildButSameLengthReplacementsAndChoicesDo() = runBlocking(Dispatchers.IO) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val db = RexyDatabase.create(app)
        val song = LocalSong(1, "Draft test", "Fixture", 1000, Uri.EMPTY, persistentKey = "draft-search-test")
        val key = song.stableKey
        val row = LyricsEntry(key, "fetched", song.title, song.artist, "", 1000, """{"plainLyrics":"paper kites drift"}""", false, null)
        val events = Channel<Unit>(Channel.UNLIMITED)
        val observer = launch {
            LyricsRepository.storedLyricsChanges(app, listOf(song)).collect { events.send(Unit) }
        }
        suspend fun awaitChange() = withTimeout(5000) { events.receive() }
        try {
            awaitChange()
            db.lyrics().put(row)
            awaitChange()
            db.lyrics().put(row.copy(source = "draft"))
            assertNull(withTimeoutOrNull(500) { events.receive() })
            db.lyrics().removeDraft(key)
            assertNull(withTimeoutOrNull(500) { events.receive() })
            db.lyrics().put(row.copy(payload = row.payload.replace("paper", "glass")))
            awaitChange()
            db.lyrics().putSourceChoice(LyricsSourceChoice(key, "fetched"))
            awaitChange()
            db.lyrics().removeDownloaded(key)
            awaitChange()
        } finally {
            observer.cancel()
            db.lyrics().removeDraft(key)
            db.lyrics().removeDownloaded(key)
            db.openHelper.writableDatabase.execSQL("DELETE FROM lyrics_source_choices WHERE songKey = ?", arrayOf(key))
        }
    }
}
