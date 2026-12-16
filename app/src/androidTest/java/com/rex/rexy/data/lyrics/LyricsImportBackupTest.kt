package com.rex.rexy.data.lyrics

import android.content.ContentUris
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsImportBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun localFilesStaySeparateAndUnfinishedDraftSurvivesBackupRestore() = runBlocking(Dispatchers.IO) {
        val media = MetadataCorrectionTest.installFixture(app, "mp3")
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
        val db = RexyDatabase.create(app)
        val directory = File(app.cacheDir, "lyric-shares").apply { mkdirs() }
        val plain = File.createTempFile("import-", ".txt", directory)
        val synced = File.createTempFile("import-", ".lrc", directory)
        val backup = File.createTempFile("lyrics-test-", ".rexybackup", app.cacheDir)
        fun document(file: File): Uri = FileProvider.getUriForFile(app, "${app.packageName}.lyrics-share", file)
        fun clearFixtureLyrics() = db.openHelper.writableDatabase.execSQL(
            "DELETE FROM lyrics_entries WHERE songKey = ?", arrayOf(song.stableKey)
        )

        try {
            assertEquals(LyricsResult.Plain("Pasted first line", true),
                LyricsRepository.importText(app, song, "Pasted first line"))
            val pasted = LyricsRepository.importText(app, song,
                "[00:01.000]Pasted first line\n[00:03.000]Pasted second line") as LyricsResult.Synced
            assertEquals(listOf(1_000L, 3_000L), pasted.lines.map { it.timeMs })
            assertEquals(pasted, LyricsRepository.availableSources(app, song)[IMPORTED_LYRIC_SOURCE])

            plain.writeText("\uFEFFFirst line\nSecond line")
            assertEquals(LyricsResult.Plain("First line\nSecond line", true),
                LyricsRepository.importFile(app, song, document(plain)))
            synced.writeText("[offset:100]\n[00:00.200][00:00.400]First line\n[00:00.600]Second line")
            val imported = LyricsRepository.importFile(app, song, document(synced)) as LyricsResult.Synced
            assertEquals(listOf(100L, 300L, 500L), imported.lines.map { it.timeMs })
            assertTrue(imported.fromLocalFile)

            val user = LyricsSyncDraft(listOf("First line", "Second line"), listOf(150L, 500L), true)
            val draft = user.clear(1)
            val expectedUser = LyricsRepository.saveUserSync(app, song, user)
            LyricsRepository.keepSyncDraft(app, song, draft)
            db.lyrics().put(LyricsEntry(song.stableKey, "fetched", song.title, song.artist, song.album,
                song.durationMs, """{"plainLyrics":"Downloaded version"}""", false, null))

            val sources = LyricsRepository.availableSources(app, song)
            assertEquals(expectedUser, sources["user"])
            assertEquals(imported, sources[IMPORTED_LYRIC_SOURCE])
            assertEquals(LyricsResult.Plain("Downloaded version"), sources["fetched"])
            assertEquals(draft, LyricsRepository.readSyncDraft(app, song))

            RexyBackupExporter.export(app, Uri.fromFile(backup))
            RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).use { preview ->
                assertTrue(preview.counts.getValue("Synchronization drafts") >= 1)
                clearFixtureLyrics()
                assertNull(LyricsRepository.readSyncDraft(app, song))
                RexyBackupRestorer.restore(app, preview)
                assertEquals(draft, LyricsRepository.readSyncDraft(app, song))
                assertEquals(sources, LyricsRepository.availableSources(app, song))

                val localDraft = draft.copy(times = listOf(200L, null))
                LyricsRepository.keepSyncDraft(app, song, localDraft)
                RexyBackupRestorer.restore(app, preview)
                assertEquals(localDraft, LyricsRepository.readSyncDraft(app, song))
                LyricsRepository.saveUserSync(app, song, user)
                assertNull(LyricsRepository.readSyncDraft(app, song))
                assertEquals(imported, LyricsRepository.availableSources(app, song)[IMPORTED_LYRIC_SOURCE])
            }
        } finally {
            clearFixtureLyrics()
            app.contentResolver.delete(media, null, null)
            listOf(plain, synced, backup).forEach { it.delete() }
        }
    }
}
