package com.rex.rexy.ui.player

import android.net.Uri
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.SongMemoryStore
import com.rex.rexy.playback.momentStartPosition
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SongMomentsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val songKey = SongKey.of("Moment test song", "Test artist", "Test album", 120_000)

    @Test
    fun migrationPreservesNotesAndMomentsSurviveReopening() {
        val name = "moments-test-${UUID.randomUUID()}.db"
        val old = SongMemory("original", songKey, "Moment test song", "Test artist", "Test album",
            120_000, "Original note", 1, 2)
        fun open() = Room.databaseBuilder(context, RexyDatabase::class.java, name)
            .addMigrations(RexyDatabase.MIGRATION_8_9, RexyDatabase.MIGRATION_9_10,
                RexyDatabase.MIGRATION_10_11, RexyDatabase.MIGRATION_11_12).build()

        try {
            val initial = open()
            try { initial.memories().insert(old) } finally { initial.close() }
            // Reconstruct the tables changed since v8 in this disposable database.
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("ALTER TABLE song_memories RENAME TO memories_v9")
                db.execSQL("""
                    CREATE TABLE song_memories (
                        id TEXT NOT NULL PRIMARY KEY, songKey TEXT NOT NULL, title TEXT NOT NULL,
                        artist TEXT NOT NULL, album TEXT NOT NULL, durationMs INTEGER NOT NULL,
                        text TEXT NOT NULL, createdAtMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("INSERT INTO song_memories SELECT id, songKey, title, artist, album, durationMs, text, createdAtMs, updatedAtMs FROM memories_v9")
                db.execSQL("DROP TABLE memories_v9")
                db.execSQL("CREATE INDEX index_song_memories_songKey_createdAtMs ON song_memories (songKey, createdAtMs)")
                db.execSQL("DROP TABLE music_metadata")
                db.execSQL("DROP TABLE lyrics_timing")
                db.execSQL("CREATE TABLE lyrics_timing (songKey TEXT NOT NULL PRIMARY KEY, offsetMs INTEGER NOT NULL)")
                db.version = 8
            }

            val moment = old.copy(id = "moment", text = "", playbackPositionMs = 2_000, lyricText = "Saved line")
            val migrated = open()
            try {
                assertEquals(listOf(old), migrated.memories().readAll())
                migrated.memories().insert(moment)
                assertEquals(1, migrated.memories().update(moment.id, songKey, "Edited note", 3))
            } finally { migrated.close() }

            val reopened = open()
            try {
                assertEquals(moment.copy(text = "Edited note", updatedAtMs = 3), reopened.memories().readAll().first())
                assertEquals(1, reopened.memories().delete(moment.id, songKey))
                assertEquals(listOf(old), reopened.memories().readAll())
            } finally { reopened.close() }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun acceptsOldBackupsAndNoteFreeMoments() = runBlocking<Unit> {
        for (version in 1..3) {
            val fixture = File.createTempFile("moment-backup-", ".json", context.cacheDir)
            try {
                val backup = JSONObject().put("format", RexyBackupExporter.FORMAT)
                    .put("version", version).put("songKeyVersion", 1).put("createdAtMs", 1)
                val counts = JSONObject()
                for (field in listOf("favorites", "playlists", "playlistTracks", "lyrics", "lyricsTiming", "playEvents", "recentSongs")) {
                    backup.put(field, JSONArray())
                    counts.put(field, 0)
                }
                if (version >= 2) {
                    val entry = JSONObject().put("id", "entry").put("songKey", songKey)
                        .put("title", "Moment test song").put("artist", "Test artist").put("album", "Test album")
                        .put("durationMs", 120_000).put("createdAtMs", 1).put("updatedAtMs", 2)
                        .put("text", if (version == 3) "" else "Original note")
                    if (version == 3) entry.put("playbackPositionMs", 2500).put("lyricText", "Saved line")
                    backup.put("songMemories", JSONArray().put(entry))
                    counts.put("songMemories", 1)
                }
                backup.put("counts", counts).put("warnings", JSONArray())
                    .put("settings", JSONObject().put("autoFetchLyrics", true)
                        .put("keepLyricsScreenAwake", true).put("recentSearches", JSONArray()))
                fixture.writeText(backup.toString())

                val entries = RexyBackupRestorer.inspect(context, Uri.fromFile(fixture)).data.memories
                when (version) {
                    1 -> assertTrue(entries.isEmpty())
                    2 -> {
                        assertEquals("Original note", entries.single().text)
                        assertNull(entries.single().playbackPositionMs)
                    }
                    3 -> {
                        val moment = entries.single()
                        assertEquals(2500L, moment.playbackPositionMs)
                        assertEquals("Saved line", moment.lyricText)
                        assertEquals("", moment.text)
                        assertNull(SongMemoryStore.resolveForPlayback(context, moment))
                    }
                }
            } finally { fixture.delete() }
        }
    }

    @Test
    fun reliveClampsLeadInAtBeginning() {
        assertEquals(0L, momentStartPosition(2_500, 120_000))
        assertEquals(3_500L, momentStartPosition(8_500, 120_000))
        assertEquals(4_000L, momentStartPosition(10_000, 4_000))
    }

    @Test
    fun lyricTimingIncludesOffsetAndClampsToSong() {
        assertEquals(4_500L, lyricPlaybackPosition(4_000L, 500, 10_000L))
        assertEquals(0L, lyricPlaybackPosition(200L, -500, 10_000L))
        assertEquals(10_000L, lyricPlaybackPosition(9_800L, 500, 10_000L))
    }
}
