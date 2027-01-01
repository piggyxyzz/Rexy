package com.rex.rexy.data.metadata

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.taglib.TagLib
import com.rex.rexy.data.artist.ArtistProfileRequest
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.*
import com.rex.rexy.data.lyrics.LyricsCalibration
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MetadataCorrectionTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = RexyDatabase.create(app)
    private val artistId = "00000000-0000-0000-0000-000000000007"
    private val selected = MusicMetadata("00000000-0000-0000-0000-000000000008", "Verified title", "Verified singer",
        listOf(artistId), "Verified album", null, null, 2021)
    private val edit = AudioTagEdit(selected.title, selected.artist, selected.album!!, "2021", selected)

    @Test fun stagedWritesKeepEncodedAudioArtworkAndUnrelatedTags() = runBlocking(Dispatchers.IO) {
        for (extension in listOf("mp3", "flac", "m4a")) {
            val file = fixture(app, extension)
            try {
                val uri = Uri.fromFile(file)
                val before = readEmbeddedTags(app, uri)
                withTagFile(app, uri, "r") { assertTrue(TagLib.getPictures(it).isNotEmpty()) }
                val fingerprint = audioDigest(app, uri)
                assertTrue(actualDuration(app, uri) in 5900..6200)
                val comment = before.entries.single { "Rexy fixture comment" in it.value }
                val lyrics = before.entries.single { "Rexy fixture lyrics" in it.value }
                val after = stageAudioTags(app, file, edit, fingerprint)
                assertEquals(listOf(selected.title), after["TITLE"])
                assertEquals(listOf(selected.artist), after["ARTIST"])
                assertEquals(listOf(selected.album), after["ALBUM"])
                assertEquals(listOf("2021"), after["DATE"])
                assertEquals(comment.value.distinct(), after[comment.key]?.distinct())
                assertEquals(lyrics.value.distinct(), after[lyrics.key]?.distinct())
                assertEquals(fingerprint, audioDigest(app, uri))
            } finally { file.delete() }
        }
    }

    @Test fun migrationKeepsPriorCorrectionsAndQueue() = runBlocking(Dispatchers.IO) {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        val name = "tag-identity-migration-${UUID.randomUUID()}.db"
        val key = "0".repeat(24)
        val draft = MetadataCorrection(key, "Draft title", "Draft artist", null)
        val queue = PlaybackQueueEntry(0, "8", "content://media/external/audio/media/8", "Title", "Artist")
        try {
            createPreviousDatabase(app, name, 12) { db ->
                db.execSQL("INSERT INTO metadata_corrections VALUES (?, ?, ?, NULL, NULL, NULL)",
                    arrayOf(draft.originalKey, draft.correctedTitle, draft.correctedArtist))
                db.execSQL("INSERT INTO playback_queue VALUES (?, ?, ?, ?, ?)",
                    arrayOf<Any>(queue.queueIndex, queue.mediaId, queue.uri, queue.title, queue.artist))
            }
            val migrated = openMigratedDatabase(app, name)
            try {
                assertEquals(draft, migrated.musicMetadata().correction(key))
                assertEquals(queue, migrated.playback().readQueue().single())
                assertTrue(migrated.songFileIdentities().all().isEmpty())
            } finally { migrated.close() }
        } finally { app.deleteDatabase(name) }
    }

    @Test fun foreignMediaIsUntouchedWithoutAWriteGrant() = runBlocking(Dispatchers.IO) {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(app.packageName, Manifest.permission.READ_MEDIA_AUDIO)
        val name = "rexy-consent-${UUID.randomUUID()}.mp3"
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
        shell("content insert --uri $collection --bind _display_name:s:$name " +
            "--bind mime_type:s:audio/mpeg --bind relative_path:s:Music/RexyInstrumentation/ --bind is_pending:i:1")
        val file = fixture(app, "mp3")
        var created: Uri? = null
        try {
            val query = shell("content query --uri $collection?includePending=1 --projection _id --where _display_name='$name'")
            val id = checkNotNull(Regex("_id=([0-9]+)").find(query)?.groupValues?.get(1)?.toLongOrNull()) { query }
            val uri = ContentUris.withAppendedId(collection, id)
            created = uri
            val descriptors = automation.executeShellCommandRw("content write --uri $uri")
            ParcelFileDescriptor.AutoCloseOutputStream(descriptors[1]).use { output ->
                file.inputStream().use { it.copyTo(output) }
            }
            ParcelFileDescriptor.AutoCloseInputStream(descriptors[0]).use { it.readBytes() }
            shell("content update --uri $uri --bind is_pending:i:0")
            val song = requireNotNull(LocalSongReader.readById(app, id))
            val before = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val editor = AudioTagEditor(app)
            assertTrue(editor.save(song, edit) is AudioTagEditor.Result.NeedsConsent)
            assertTrue(editor.save(song, edit) is AudioTagEditor.Result.NeedsConsent)
            assertArrayEquals(before, app.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            assertNull(db.songFileIdentities().all().firstOrNull { it.path == song.mediaPath })
        } finally {
            if (created != null) shell("content delete --uri $created?includePending=1")
            else shell("content delete --uri $collection?includePending=1 --where _display_name='$name'")
            file.delete()
        }
    }

    @Test fun interruptedInPlaceCopyRestoresOriginalAndVerifiesCompletedWrite() {
        val original = fixture(app, "mp3")
        val root = File(app.cacheDir, "journal-${UUID.randomUUID()}")
        try {
            val bytes = original.readBytes()
            ParcelFileDescriptor.open(original, ParcelFileDescriptor.MODE_READ_WRITE).use { fd ->
                val journal = AudioTagJournal(root, original.path, "mp3")
                journal.prepare(fd)
                stageAudioTags(app, journal.edited, edit, audioDigest(app, Uri.fromFile(original)))
                journal.arm(fd)
                original.outputStream().use { it.write(journal.edited.readBytes().copyOf(1000)) }
                assertTrue(AudioTagJournal(root, original.path, "mp3").recover(fd, acceptCompleted = true))
                assertArrayEquals(bytes, original.readBytes())

                journal.prepare(fd)
                stageAudioTags(app, journal.edited, edit, audioDigest(app, Uri.fromFile(original)))
                val expected = journal.edited.readBytes()
                journal.writeVerified(fd, journal.edited, journal.arm(fd))
                assertTrue(AudioTagJournal(root, original.path, "mp3").recover(fd, acceptCompleted = true))
                assertArrayEquals(expected, original.readBytes())
            }
        } finally { original.delete(); root.deleteRecursively() }
    }

    @Test fun confirmedWriteSurvivesMediaStoreRescanAndPreservesPersonalData() = runBlocking(Dispatchers.IO) {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        check(app.packageName == "com.rex.rexy.instrumented")
        // The unedited MP3 and Library's FLAC otherwise share a stable song key.
        val uri = installFixture(app, "mp3") { file ->
            val original = edit.copy(title = "Original ${UUID.randomUUID()}", recording = null)
            stageAudioTags(app, file, original, audioDigest(app, Uri.fromFile(file)))
        }
        try {
            verifyConfirmedWrite(uri)
        } finally {
            app.contentResolver.delete(uri, null, null)
        }
    }

    private suspend fun verifyConfirmedWrite(uri: Uri) {
        val id = ContentUris.parseId(uri)
        val raw = requireNotNull(LocalSongReader.readById(app, id))
        val key = raw.stableKey
        val playlistId = "tag-test-${UUID.randomUUID()}"
        val timing = LyricsTimingEntry(key, 120, LyricsCalibration("b".repeat(64), 2000, 3000, 4500, 5000, 0))
        val fetchedPayload = JSONObject().put("syncedLyrics", "[00:02.00] saved words").toString()
        val userPayload = JSONObject().put("syncedLyrics", "[00:04.50] my words").toString()
        val lyric = LyricsEntry(key, "fetched", raw.title, raw.artist, raw.album, raw.durationMs, fetchedPayload, true, null)
        val ownLyric = lyric.copy(source = "user", payload = userPayload)
        val moment = SongMemory(playlistId, key, raw.title, raw.artist, raw.album, raw.durationMs, "note", 1, 2, 3000, "line")
        val history = MusicCollectionEntry.fromSong("history", raw, 1)
        val savedDraft = MetadataCorrection(key, "Legacy draft", "Legacy singer", null)
        val queueIndex = (db.playback().readQueue().lastOrNull()?.queueIndex ?: -1) + 1
        var matchedKey: String? = null
        try {
            db.favorites().put(FavoriteEntry.fromSong(raw, 1))
            db.playlists().insertPlaylist(PlaylistEntry(playlistId, "Isolated fixture", 0))
            db.playlists().insertTracks(listOf(PlaylistTrack(playlistId, key, raw.title, raw.artist, raw.album, raw.durationMs, 0)))
            db.collections().put(history)
            db.playEvents().insert(PlayEvent(0, key, raw.title, raw.artist, raw.album, raw.durationMs, 1, 12000, false))
            db.playback().putQueue(listOf(PlaybackQueueEntry(queueIndex, raw.id.toString(), raw.uri.toString(), raw.title, raw.artist)))
            db.lyrics().put(lyric)
            db.lyrics().put(ownLyric)
            db.lyricsTiming().put(timing)
            db.memories().insert(moment)
            db.musicMetadata().putCorrection(savedDraft)

            val before = audioDigest(app, raw.uri)
            val editor = AudioTagEditor(app)
            val beforeMove = edit.copy(title = "Before moving", recording = null)
            val populated = editor.save(raw, beforeMove) as AudioTagEditor.Result.Saved
            val cleared = editor.save(populated.song, beforeMove.copy(album = "", year = "")) as AudioTagEditor.Result.Saved
            val tags = readEmbeddedTags(app, cleared.song.uri)
            assertFalse("ALBUM" in tags || "DATE" in tags)
            assertEquals(key, cleared.song.stableKey)
            assertEquals(key, db.playlists().readTracks(playlistId).single().songKey)
            assertTrue(db.collections().readCollection("history").contains(history))
            assertTrue(db.playEvents().readAllForBackup().any { it.songKey == key })

            val first = editor.save(cleared.song, beforeMove) as AudioTagEditor.Result.Saved
            val moved = moveFixture(uri)
            assertNotEquals(first.song.mediaPath, moved.mediaPath)
            assertNotEquals(key, moved.tagKey)
            assertEquals(first.song.tagKey, moved.tagKey)
            assertEquals(first.song.tagRevision, moved.tagRevision)
            assertEquals(key, moved.stableKey)
            assertEquals(before, audioDigest(app, moved.uri))
            val stale = raw.copy(mediaPath = moved.mediaPath, artworkRevision = moved.artworkRevision)
            assertEquals(key, SongFileIdentities.resolveOne(app, stale).stableKey)

            val result = editor.save(moved, edit) as AudioTagEditor.Result.Saved
            matchedKey = result.song.metadataKey
            val reread = requireNotNull(LocalSongReader.readById(app, result.song.id))
            assertEquals(selected.title, reread.title)
            assertEquals(listOf(selected.title), readEmbeddedTags(app, reread.uri)["TITLE"])
            assertEquals(key, reread.stableKey)
            assertNotEquals(moved.tagKey, reread.tagKey)
            assertNotEquals(raw.tagKey, reread.tagKey)
            assertEquals(before, audioDigest(app, reread.uri))
            val identity = db.songFileIdentities().all().single { it.songKey == key }
            assertEquals(moved.mediaPath, identity.path)
            assertEquals(reread.tagKey, identity.tagKey)
            assertEquals(before, identity.audioDigest)
            assertNotEquals(first.song.tagRevision, identity.revision)
            assertEquals(identity.revision, reread.tagRevision)
            assertEquals(key, db.favorites().readAll().first { it.songKey == key }.songKey)
            assertEquals(key, db.playlists().readTracks(playlistId).single().songKey)
            assertTrue(db.collections().readCollection("history").contains(history))
            assertTrue(db.playEvents().readAllForBackup().any { it.songKey == key })
            assertEquals(key, db.playback().readQueue().first { it.uri == raw.uri.toString() }.songKey)
            assertEquals(setOf(lyric, ownLyric), db.lyrics().forSong(key).toSet())
            assertEquals(timing, db.lyricsTiming().find(key))
            assertTrue(db.memories().readAll().contains(moment))
            val displayed = MusicMetadataRepository(db.musicMetadata()).observeLibrary(flowOf(listOf(reread))).first()!!.single()
            assertEquals(selected.title, displayed.displayTitle)
            assertEquals(savedDraft, displayed.correction)
            assertEquals(artistId, ArtistProfileRequest.fromSongs(selected.artist, listOf(displayed)).musicBrainzArtistId)

            val impostor = raw.copy(id = -1, uri = Uri.EMPTY, mediaPath = "/another-file.mp3")
            val resolved = SongFileIdentities.resolve(app, listOf(reread, impostor))
            assertEquals(key, resolved.first().stableKey)
            assertNotEquals(key, resolved.last().stableKey)
            val unindexed = fixture(app, "mp3")
            try {
                val copy = raw.copy(uri = Uri.fromFile(unindexed), mediaPath = unindexed.path, artworkRevision = null)
                assertNotEquals(key, SongFileIdentities.resolveOne(app, copy).stableKey)
            } finally { unindexed.delete() }

            val backup = File.createTempFile("tag-editor", ".rexybackup", app.cacheDir)
            try {
                RexyBackupExporter.export(app, Uri.fromFile(backup))
                RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).use { preview ->
                    val exported = preview.data.identities.single { it.songKey == key }
                    assertEquals(SongFileIdentity(key, "", reread.tagKey, before), exported)
                    assertTrue(preview.data.corrections.contains(savedDraft))
                    val portable = SongFileIdentities.resolve(app, listOf(reread.copy(persistentKey = null)), preview.data.identities)
                    assertEquals(key, portable.single().stableKey)
                    val restored = RexyBackupRestorer.restore(app, preview)
                    assertTrue(restored.warnings.none { it.contains("conflict", ignoreCase = true) })
                }
            } finally { backup.delete() }
        } finally {
            db.runInTransaction {
                db.playlists().delete(playlistId)
                db.favorites().remove(key)
                db.collections().remove(history.collection, history.uri)
                db.memories().delete(moment.id, key)
                matchedKey?.let { db.musicMetadata().invalidate(it) }
                with(db.openHelper.writableDatabase) {
                    execSQL("DELETE FROM playback_queue WHERE uri = ?", arrayOf(raw.uri.toString()))
                    execSQL("DELETE FROM play_events WHERE songKey = ?", arrayOf(key))
                    execSQL("DELETE FROM lyrics_entries WHERE songKey = ?", arrayOf(key))
                    execSQL("DELETE FROM lyrics_timing WHERE songKey = ?", arrayOf(key))
                    execSQL("DELETE FROM metadata_corrections WHERE originalKey = ?", arrayOf(key))
                    execSQL("DELETE FROM song_file_identities WHERE songKey = ?", arrayOf(key))
                }
            }
            MusicCollections.refreshAfterRestore(app)
        }
    }

    @Test fun ambiguousRelocationLeavesBothCopiesUntouched() = withMovedFixture { moved, identity ->
        val bytes = readBytes(moved.uri)
        val duplicate = installFixture(app, "mp3") { it.writeBytes(bytes) }
        try {
            val copies = LocalSongReader.read(app).filter { it.id == moved.id || it.id == ContentUris.parseId(duplicate) }
            assertEquals(2, copies.size)
            for (copy in copies) {
                assertTrue(copy.tagKey == identity.tagKey || copy.tagKey == identity.songKey)
                assertEquals(identity.audioDigest, audioDigest(app, copy.uri))
                assertNotEquals(identity.songKey, copy.stableKey)
                assertEquals(copy.stableKey, LocalSongReader.readById(app, copy.id)?.stableKey)
                assertRejected(copy)
            }
            assertRejected(moved)
            assertArrayEquals(bytes, readBytes(moved.uri))
            assertArrayEquals(bytes, readBytes(duplicate))
        } finally { app.contentResolver.delete(duplicate, null, null) }
    }

    @Test fun conflictingDestinationCannotClaimTheMovedFile() = withMovedFixture { moved, identity ->
        val conflict = identity.copy(songKey = identity.tagKey, path = requireNotNull(moved.mediaPath),
            audioDigest = "0".repeat(64), indexStamp = "")
        db.songFileIdentities().put(conflict)
        assertRejected(moved)
        val reread = requireNotNull(LocalSongReader.readById(app, moved.id))
        assertNotEquals(identity.songKey, reread.stableKey)
        assertRejected(reread)
    }

    @Test fun competingIdentitiesCannotClaimOneRelocatedFile() = withMovedFixture { moved, identity ->
        val other = SongFileIdentity(identity.tagKey, "", moved.tagKey, identity.audioDigest)
        db.songFileIdentities().put(other)
        val ambiguous = LocalSongReader.read(app).single { it.id == moved.id }
        assertNotEquals(identity.songKey, ambiguous.stableKey)
        assertNotEquals(other.songKey, ambiguous.stableKey)
        assertRejected(ambiguous)
    }

    @Test fun matchingIndexStampStillRequiresTheSavedAudioFingerprint() = withMovedFixture { moved, identity ->
        assumeTrue(Build.VERSION.SDK_INT >= 30)
        val unrelated = fixture(app, "flac")
        val digest = try { audioDigest(app, Uri.fromFile(unrelated)) } finally { unrelated.delete() }
        assertNotEquals(identity.audioDigest, digest)
        db.songFileIdentities().put(identity.copy(path = requireNotNull(moved.mediaPath),
            audioDigest = digest, indexStamp = requireNotNull(moved.indexStamp())))
        val indexed = requireNotNull(LocalSongReader.readById(app, moved.id))
        assertEquals(identity.songKey, indexed.stableKey)
        assertEquals("The audio file was replaced during editing.", assertRejected(indexed).message)
    }

    @Test fun failedCommitAfterRelocationRestoresFileAndPriorIdentity() = withMovedFixture { moved, identity ->
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL("""
            CREATE TEMP TRIGGER fail_tag_commit BEFORE INSERT ON song_file_identities
            WHEN NEW.songKey = '${identity.songKey}' AND NEW.tagKey != '${identity.tagKey}'
            BEGIN SELECT RAISE(ABORT, 'test tag commit failure'); END
        """.trimIndent())
        try {
            val failure = assertRejected(moved)
            assertTrue(failure.cause?.message.orEmpty().contains("test tag commit failure"))
        } finally { sqlite.execSQL("DROP TRIGGER fail_tag_commit") }
        val retry = requireNotNull(LocalSongReader.readById(app, moved.id))
        val next = edit.copy(title = "Retry ${identity.songKey}", recording = null)
        val saved = AudioTagEditor(app).save(retry, next) as AudioTagEditor.Result.Saved
        assertEquals(identity.songKey, saved.song.stableKey)
        assertEquals(next.title, saved.song.title)
    }

    private suspend fun assertRejected(song: LocalSong): TagEditException {
        val before = readBytes(song.uri)
        val identities = db.songFileIdentities().all().toSet()
        val result = runCatching { AudioTagEditor(app).save(song, edit) }
        val failure = result.exceptionOrNull()
        assertTrue("Expected a rejected edit, got $result", failure is TagEditException)
        assertArrayEquals(before, readBytes(song.uri))
        assertEquals(identities, db.songFileIdentities().all().toSet())
        return failure as TagEditException
    }

    private fun readBytes(uri: Uri) = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun withMovedFixture(test: suspend (LocalSong, SongFileIdentity) -> Unit) = runBlocking<Unit>(Dispatchers.IO) {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val suffix = UUID.randomUUID()
        val uri = installFixture(app, "mp3") { file ->
            val original = edit.copy(title = "Original $suffix", recording = null)
            stageAudioTags(app, file, original, audioDigest(app, Uri.fromFile(file)))
        }
        try {
            val raw = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
            val first = edit.copy(title = "Edited $suffix", recording = null)
            assertTrue(AudioTagEditor(app).save(raw, first) is AudioTagEditor.Result.Saved)
            val identity = db.songFileIdentities().all().single { it.songKey == raw.stableKey }
            val moved = moveFixture(uri)
            assertNotEquals(identity.path, moved.mediaPath)
            assertEquals(identity.songKey, moved.stableKey)
            test(moved, identity)
        } finally { app.contentResolver.delete(uri, null, null) }
    }

    private fun moveFixture(uri: Uri): LocalSong {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/RexyInstrumentation/Moved/")
        }
        assertEquals(1, app.contentResolver.update(uri, values, null, null))
        val moved = LocalSongReader.read(app).single { it.id == ContentUris.parseId(uri) }
        assertEquals(moved.stableKey, LocalSongReader.readById(app, moved.id)?.stableKey)
        return moved
    }

    companion object {
        fun fixture(context: Context, extension: String): File =
            File.createTempFile("rexy-audio-fixture-", ".$extension", context.cacheDir).also { file ->
                val assets = InstrumentationRegistry.getInstrumentation().context.assets
                assets.open("tag-editor/fixture.$extension").use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }

        fun installFixture(context: Context, extension: String, prepare: (File) -> Unit = {}): Uri {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "rexy-tag-test-${UUID.randomUUID()}.$extension")
                put(MediaStore.MediaColumns.MIME_TYPE, when (extension) {
                    "mp3" -> "audio/mpeg"
                    "flac" -> "audio/flac"
                    else -> "audio/mp4"
                })
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/RexyInstrumentation")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
            val uri = requireNotNull(resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
            val file = fixture(context, extension)
            try {
                prepare(file)
                resolver.openOutputStream(uri)!!.use { output -> file.inputStream().use { it.copyTo(output) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                return uri
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            } finally { file.delete() }
        }
    }
}
