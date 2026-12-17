package com.rex.rexy.data.lyrics

import android.content.ContentUris
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.LyricsSourceChoice
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.createPreviousDatabase
import com.rex.rexy.data.local.openMigratedDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsImportBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun explicitSourceWinsOnReloadAndFallsBackWhileItIsMissing() = runBlocking<Unit>(Dispatchers.IO) {
        val media = MetadataCorrectionTest.installFixture(app, "mp3")
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
        val db = RexyDatabase.create(app)
        val downloaded = LyricsEntry(song.stableKey, "fetched", song.title, song.artist, song.album,
            song.durationMs, """{"plainLyrics":"Downloaded version"}""", false, null)
        suspend fun load() = LyricsRepository.load(app, song, song.durationMs, allowNetwork = false)

        try {
            val imported = LyricsRepository.importText(app, song, "Imported version")
            db.lyrics().put(downloaded)
            assertEquals(imported, load())

            LyricsRepository.selectSource(app, song, "fetched")
            assertEquals("fetched", db.lyrics().sourceChoice(song.stableKey))
            assertEquals(LyricsResult.Plain("Downloaded version"), load())

            db.lyrics().removeDownloaded(song.stableKey)
            assertEquals(imported, load())
            db.lyrics().put(downloaded)
            assertEquals(LyricsResult.Plain("Downloaded version"), load())
        } finally {
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM lyrics_source_choices WHERE songKey = ?", arrayOf(song.stableKey)
            )
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM lyrics_entries WHERE songKey = ?", arrayOf(song.stableKey)
            )
            app.contentResolver.delete(media, null, null)
        }
    }

    @Test fun sourceChoiceMigrationKeepsLyricsAndTimingAndPersistsAcrossDatabaseReopen() {
        val name = "lyrics-source-migration-${UUID.randomUUID()}.db"
        val lyric = LyricsEntry("song", "fetched", "Title", "Artist", "Album", 1000,
            """{"plainLyrics":"Saved lyrics"}""", false, null)
        try {
            createPreviousDatabase(app, name, 16) { db ->
                db.execSQL(
                    "INSERT INTO lyrics_entries (songKey,source,title,artist,album,durationMs,payload,isSynced) VALUES (?,?,?,?,?,?,?,?)",
                    arrayOf<Any>(lyric.songKey, lyric.source, lyric.title, lyric.artist, lyric.album,
                        lyric.durationMs, lyric.payload, 0)
                )
                db.execSQL("INSERT INTO lyrics_timing (songKey, offsetMs) VALUES ('song', 125)")
            }
            val migrated = openMigratedDatabase(app, name)
            try {
                assertEquals(lyric, migrated.lyrics().forSong("song").single())
                assertEquals(125, migrated.lyricsTiming().find("song")?.offsetMs)
                assertNull(migrated.lyrics().sourceChoice("song"))
                migrated.lyrics().putSourceChoice(LyricsSourceChoice("song", "fetched"))
            } finally {
                migrated.close()
            }
            val reopened = openMigratedDatabase(app, name)
            try {
                assertEquals("fetched", reopened.lyrics().sourceChoice("song"))
                assertEquals(lyric, reopened.lyrics().forSong("song").single())
            } finally {
                reopened.close()
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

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
            LyricsRepository.selectSource(app, song, "fetched")

            val plainEdit = LyricsRepository.saveEditedLyrics(
                app, song, LyricsResult.Plain("Downloaded version"), listOf("Corrected text")
            )
            assertEquals(LyricsResult.Plain("Corrected text"), plainEdit)
            assertEquals(plainEdit, LyricsRepository.availableSources(app, song)[EDITED_LYRIC_SOURCE])
            assertEquals(plainEdit, LyricsRepository.load(app, song, song.durationMs, allowNetwork = false))
            // Correcting a provider version does not change its original provenance.
            assertTrue(!plainEdit.fromLocalFile)
            val marks = LyricsCalibration(imported.fingerprint, 100L, 150L, 500L, 600L, 0)
            LyricsTimingStore.save(app, song, 120)
            LyricsTimingStore.saveCalibration(app, song, marks)
            val timingBeforeEdit = db.lyricsTiming().find(song.stableKey)
            LyricsRepository.selectSource(app, song, IMPORTED_LYRIC_SOURCE)
            val edited = LyricsRepository.saveEditedLyrics(
                app, song, imported, listOf("Corrected first", "Corrected first", "Corrected second"), marks
            ) as LyricsResult.Synced
            assertEquals(imported.lines.map { it.timeMs }, edited.lines.map { it.timeMs })
            assertEquals(imported.timedLines(marks, 120, song.durationMs).map { it.timeMs },
                edited.timedLines(marks, 120, song.durationMs).map { it.timeMs })
            assertTrue(edited.fromLocalFile)
            assertEquals(timingBeforeEdit, db.lyricsTiming().find(song.stableKey))
            assertTrue(runCatching {
                LyricsRepository.saveEditedLyrics(app, song, edited,
                    listOf("[00:02.000]Invalid", "Corrected first", "Corrected second"), marks)
            }.isFailure)
            val reopened = Room.databaseBuilder(
                app, RexyDatabase::class.java, requireNotNull(db.openHelper.databaseName)
            ).build()
            try {
                assertEquals(EDITED_LYRIC_SOURCE, reopened.lyrics().sourceChoice(song.stableKey))
                assertEquals(timingBeforeEdit, reopened.lyricsTiming().find(song.stableKey))
            } finally {
                reopened.close()
            }

            val sources = LyricsRepository.availableSources(app, song)
            assertEquals(EDITED_LYRIC_SOURCE, sources.keys.first())
            assertEquals(edited, sources[EDITED_LYRIC_SOURCE])
            assertEquals(edited, LyricsRepository.load(app, song, song.durationMs, allowNetwork = false))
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
                LyricsTimingStore.save(app, song, 230)
                val previousTiming = requireNotNull(db.lyricsTiming().find(song.stableKey))
                assertEquals(230, previousTiming.offsetMs)
                LyricsRepository.discardSyncDraft(app, song)
                assertNull(LyricsRepository.readSyncDraft(app, song))
                assertEquals(sources, LyricsRepository.availableSources(app, song))
                assertEquals(previousTiming, db.lyricsTiming().find(song.stableKey))

                // Repeating discard is harmless, and saving new timing still works.
                LyricsRepository.discardSyncDraft(app, song)
                LyricsRepository.keepSyncDraft(app, song, localDraft)
                LyricsRepository.saveUserSync(app, song, user)
                assertNull(LyricsRepository.readSyncDraft(app, song))
                val afterSync = LyricsRepository.availableSources(app, song)
                assertEquals("user", afterSync.keys.first())
                assertEquals(expectedUser, LyricsRepository.load(app, song, song.durationMs, allowNetwork = false))
                assertEquals(edited, afterSync[EDITED_LYRIC_SOURCE])
                assertEquals(imported, afterSync[IMPORTED_LYRIC_SOURCE])
            }
        } finally {
            clearFixtureLyrics()
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM lyrics_source_choices WHERE songKey = ?", arrayOf(song.stableKey)
            )
            app.contentResolver.delete(media, null, null)
            listOf(plain, synced, backup).forEach { it.delete() }
        }
    }
}
