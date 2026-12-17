package com.rex.rexy.data.lyrics

import android.content.ContentUris
import android.net.Uri
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EditedLyricsProcessTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val marker = File(app.filesDir, "edited-lyrics-process-test")

    @Test fun editedSourceSurvivesAProcessRestart() = runBlocking<Unit>(Dispatchers.IO) {
        val phase = InstrumentationRegistry.getArguments().getString("editedLyricsPhase")
        if (phase == "reopen") {
            val (uri, originalPid) = marker.readLines()
            verifyAndClean(Uri.parse(uri)) {
                assertNotEquals(originalPid.toInt(), Process.myPid())
            }
        } else {
            val uri = MetadataCorrectionTest.installFixture(app, "mp3")
            val song = readSong(uri)
            var retainFixture = false
            try {
                val imported = LyricsRepository.importText(app, song, "Original lyrics")
                LyricsRepository.selectSource(app, song, IMPORTED_LYRIC_SOURCE)
                LyricsTimingStore.save(app, song, 125)
                LyricsRepository.saveEditedLyrics(app, song, imported, listOf("Edited lyrics"))
                verify(song)
                if (phase == "save") {
                    marker.writeText("$uri\n${Process.myPid()}\n")
                    retainFixture = true
                }
            } finally {
                if (!retainFixture) clean(uri, song)
            }
        }
    }

    private fun readSong(uri: Uri) = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))

    private suspend fun verifyAndClean(uri: Uri, verifyRestart: () -> Unit) {
        val song = readSong(uri)
        try {
            verifyRestart()
            verify(song)
        } finally {
            clean(uri, song)
        }
    }

    private suspend fun verify(song: LocalSong) {
        assertEquals(LyricsResult.Plain("Edited lyrics", true),
            LyricsRepository.load(app, song, song.durationMs, allowNetwork = false))
        assertEquals(LyricsResult.Plain("Original lyrics", true),
            LyricsRepository.availableSources(app, song)[IMPORTED_LYRIC_SOURCE])
        assertEquals(125, RexyDatabase.create(app).lyricsTiming().find(song.stableKey)?.offsetMs)
    }

    private fun clean(uri: Uri, song: LocalSong) {
        val db = RexyDatabase.create(app).openHelper.writableDatabase
        val key = arrayOf(song.stableKey)
        db.execSQL("DELETE FROM lyrics_source_choices WHERE songKey = ?", key)
        db.execSQL("DELETE FROM lyrics_entries WHERE songKey = ?", key)
        db.execSQL("DELETE FROM lyrics_timing WHERE songKey = ?", key)
        app.contentResolver.delete(uri, null, null)
        marker.delete()
    }
}
