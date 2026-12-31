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
import com.rex.rexy.data.local.SongFileIdentity
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.createPreviousDatabase
import com.rex.rexy.data.local.openMigratedDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsImportBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun RexyDatabase.clearFixtureLyrics(songKey: String) = with(openHelper.writableDatabase) {
        val key = arrayOf(songKey)
        execSQL("DELETE FROM lyrics_entries WHERE songKey = ?", key)
        execSQL("DELETE FROM lyrics_source_choices WHERE songKey = ?", key)
        execSQL("DELETE FROM lyrics_timing WHERE songKey = ?", key)
    }

    private fun withChoiceBackup(test: suspend (RexyDatabase, File, LyricsSourceChoice) -> Unit) =
        runBlocking<Unit>(Dispatchers.IO) {
            check(app.packageName == "com.rex.rexy.instrumented")
            val db = RexyDatabase.create(app)
            val file = File.createTempFile("source-choice-", ".rexybackup", app.cacheDir)
            val choice = LyricsSourceChoice(SongKey.of("Choice", "Fixture", "Album", 1000), "embedded")
            try {
                test(db, file, choice)
            } finally {
                db.clearFixtureLyrics(choice.songKey)
                db.openHelper.writableDatabase.execSQL(
                    "DELETE FROM song_file_identities WHERE songKey = ?", arrayOf(choice.songKey)
                )
                file.delete()
            }
        }

    @Test fun choiceWithoutCachedLyricsUsesTheStableKeyAndSkipsFileConflicts() = withChoiceBackup { db, file, choice ->
        val tagKey = SongKey.of("New tags", "Fixture", "Album", 1000)
        val identity = SongFileIdentity(choice.songKey, "", tagKey, "a".repeat(64))
        db.songFileIdentities().put(identity)
        db.lyrics().putSourceChoice(choice)
        RexyBackupExporter.export(app, Uri.fromFile(file))
        db.clearFixtureLyrics(choice.songKey)
        RexyBackupRestorer.inspect(app, Uri.fromFile(file)).use { preview ->
            assertTrue(choice in preview.data.lyricsSourceChoices)
            assertTrue(preview.missingSongs >= 1)
            val local = identity.copy(audioDigest = "b".repeat(64))
            db.songFileIdentities().put(local)
            val result = RexyBackupRestorer.restore(app, preview)
            assertTrue(result.warnings.any { it.contains("conflict") })
            assertTrue(local in db.songFileIdentities().all())
            assertNull(db.lyrics().sourceChoice(choice.songKey))

            db.songFileIdentities().put(identity)
            assertEquals(1, RexyBackupRestorer.restore(app, preview).added)
            assertEquals(choice.source, db.lyrics().sourceChoice(choice.songKey))
            assertNull(db.lyrics().sourceChoice(tagKey))
            assertTrue(db.lyrics().forSong(choice.songKey).isEmpty())
        }
    }

    @Test fun backupsWithoutChoicesKeepDestinationDefaultsAndSelections() = withChoiceBackup { db, file, choice ->
        val entry = LyricsEntry(choice.songKey, "fetched", "Choice", "Fixture", "Album", 1000,
            """{"plainLyrics":"Older download"}""", false, null)
        db.lyrics().put(entry)
        val uri = Uri.fromFile(file)
        RexyBackupExporter.export(app, uri)
        val root = JSONObject(file.readText())
        val counts = root.getJSONObject("counts")
        val lyrics = root.getJSONArray("lyrics")
        val row = (0 until lyrics.length()).map(lyrics::getJSONObject)
            .single { it.getString("songKey") == choice.songKey }
        val introduced = mapOf(11 to "lyricsSourceChoices", 9 to "lyricsDrafts", 6 to "songFileIdentities",
            5 to "metadataCorrections", 2 to "songMemories")
        for (version in 11 downTo 1) {
            introduced[version + 1]?.let { field ->
                root.remove(field)
                counts.remove(field)
            }
            val source = when (version) {
                10 -> "edited"
                9 -> "imported"
                else -> entry.source
            }
            row.put("source", source)
            file.writeText(root.put("version", version).toString())
            db.clearFixtureLyrics(choice.songKey)
            RexyBackupRestorer.inspect(app, uri).use { preview ->
                RexyBackupRestorer.restore(app, preview)
                assertEquals("v$version", entry.copy(source = source), db.lyrics().forSong(choice.songKey).single())
                assertNull("v$version", db.lyrics().sourceChoice(choice.songKey))
                db.lyrics().putSourceChoice(choice)
                RexyBackupRestorer.restore(app, preview)
                assertEquals("v$version", choice.source, db.lyrics().sourceChoice(choice.songKey))
            }
        }
    }

    @Test fun inspectionAcceptsOnlyValidSourceChoices() = withChoiceBackup { db, file, choice ->
        val uri = Uri.fromFile(file)
        db.lyrics().putSourceChoice(choice)
        RexyBackupExporter.export(app, uri)
        val field = "lyricsSourceChoices"
        fun row(source: Any = "fetched", key: String = choice.songKey) =
            JSONObject().put("songKey", key).put("source", source)
        val backup = JSONObject(file.readText())
        backup.getJSONObject("counts").put(field, 1)
        for (source in listOf("fetched", "embedded", "user", "imported", "edited")) {
            backup.put(field, JSONArray().put(row(source)))
            file.writeText(backup.toString())
            RexyBackupRestorer.inspect(app, uri).use {
                assertEquals(listOf(choice.copy(source = source)), it.data.lyricsSourceChoices)
            }
        }
        suspend fun reject(change: (JSONObject) -> Unit) {
            val root = JSONObject(backup.toString()).apply(change)
            file.writeText(root.toString())
            val error = runCatching { RexyBackupRestorer.inspect(app, uri).use {} }.exceptionOrNull()
            assertTrue("Expected rejection for ${root.opt(field)}, got $error",
                error is IllegalArgumentException || error is IllegalStateException)
        }
        reject { it.remove(field) }
        reject { it.put(field, JSONObject()) }
        reject { it.getJSONObject("counts").remove(field) }
        reject { it.getJSONObject("counts").put(field, 0) }
        reject {
            it.put(field, JSONArray().put(row()).put(row("edited")))
            it.getJSONObject("counts").put(field, 2)
        }
        val invalidRows = listOf(row("draft"), row("unknown"), row(42), row(key = "legacy:uri"),
            row(key = "z".repeat(24)), row().apply { remove("source") }, row().apply { remove("songKey") })
        for (invalid in invalidRows) {
            reject { it.put(field, JSONArray().put(invalid)) }
        }
        assertEquals(choice.source, db.lyrics().sourceChoice(choice.songKey))
    }

    @Test fun explicitSourceWinsOnReloadAndFallsBackWhileItIsMissing() = runBlocking<Unit>(Dispatchers.IO) {
        val media = MetadataCorrectionTest.installFixture(app, "mp3")
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
        val db = RexyDatabase.create(app)
        val backup = File.createTempFile("missing-source-", ".rexybackup", app.cacheDir)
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
            RexyBackupExporter.export(app, Uri.fromFile(backup))
            db.clearFixtureLyrics(song.stableKey)
            RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).use { preview ->
                RexyBackupRestorer.restore(app, preview)
                assertEquals(imported, load())
                assertEquals("fetched", db.lyrics().sourceChoice(song.stableKey))
                assertEquals(0, RexyBackupRestorer.restore(app, preview).added)
            }
            db.lyrics().put(downloaded)
            assertEquals(LyricsResult.Plain("Downloaded version"), load())
        } finally {
            db.clearFixtureLyrics(song.stableKey)
            backup.delete()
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
        suspend fun load() = LyricsRepository.load(app, song, song.durationMs, allowNetwork = false)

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
            assertEquals(plainEdit, load())
            // Correcting a provider version does not change its original provenance.
            assertTrue(!plainEdit.fromLocalFile)
            val marks = LyricsCalibration(imported.fingerprint, 100L, 150L, 500L, 600L, 0)
            LyricsTimingStore.save(app, song, 120)
            LyricsTimingStore.saveCalibration(app, song, marks)
            val timingBeforeEdit = requireNotNull(db.lyricsTiming().find(song.stableKey))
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
            assertEquals(edited, load())
            assertEquals(expectedUser, sources["user"])
            assertEquals(imported, sources[IMPORTED_LYRIC_SOURCE])
            assertEquals(LyricsResult.Plain("Downloaded version"), sources["fetched"])
            assertEquals(draft, LyricsRepository.readSyncDraft(app, song))

            // Pick a version that would lose to the newer local edit without the choice.
            LyricsRepository.selectSource(app, song, "fetched")
            assertEquals(sources.getValue("fetched"), load())
            RexyBackupExporter.export(app, Uri.fromFile(backup))
            db.clearFixtureLyrics(song.stableKey)
            assertTrue(db.lyrics().forSong(song.stableKey).isEmpty())
            assertNull(db.lyrics().sourceChoice(song.stableKey))
            assertNull(db.lyricsTiming().find(song.stableKey))
            assertNull(LyricsRepository.readSyncDraft(app, song))
            RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).use { preview ->
                assertTrue(preview.counts.getValue("Synchronization drafts") >= 1)
                assertTrue(preview.counts.getValue("Lyrics source choices") >= 1)
                RexyBackupRestorer.restore(app, preview)
                assertEquals(draft, LyricsRepository.readSyncDraft(app, song))
                assertEquals(sources, LyricsRepository.availableSources(app, song))
                assertEquals(timingBeforeEdit, db.lyricsTiming().find(song.stableKey))
                assertEquals("fetched", db.lyrics().sourceChoice(song.stableKey))
                assertEquals(sources.getValue("fetched"), load())

                val localDraft = draft.copy(times = listOf(200L, null))
                LyricsRepository.keepSyncDraft(app, song, localDraft)
                LyricsRepository.selectSource(app, song, IMPORTED_LYRIC_SOURCE)
                LyricsTimingStore.save(app, song, 230)
                val previousTiming = requireNotNull(db.lyricsTiming().find(song.stableKey))
                assertEquals(230, previousTiming.offsetMs)
                assertEquals(0, RexyBackupRestorer.restore(app, preview).added)
                assertEquals(IMPORTED_LYRIC_SOURCE, db.lyrics().sourceChoice(song.stableKey))
                assertEquals(imported, load())
                assertEquals(localDraft, LyricsRepository.readSyncDraft(app, song))
                assertEquals(previousTiming, db.lyricsTiming().find(song.stableKey))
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
                assertEquals(expectedUser, load())
                assertEquals(edited, afterSync[EDITED_LYRIC_SOURCE])
                assertEquals(imported, afterSync[IMPORTED_LYRIC_SOURCE])
            }
        } finally {
            db.clearFixtureLyrics(song.stableKey)
            app.contentResolver.delete(media, null, null)
            listOf(plain, synced, backup).forEach { it.delete() }
        }
    }
}
