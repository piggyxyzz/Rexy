package com.rex.rexy.ui.player

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.LyricsTimingEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.lyrics.LyricsCalibration
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.LyricsFileExporter
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.timedLines
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class LyricsCalibrationTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = LyricsResult.Synced(listOf(
        LyricLine(10000, "First verse"), LyricLine(60000, "Chorus"), LyricLine(110000, "Last verse")
    ))
    private val marks = LyricsCalibration(source.fingerprint, 10000, 22000, 110000, 132000, 300)
    private val entry = LyricsTimingEntry("ab".repeat(12), 300, marks)

    @Test fun upgradeAndReopen() {
        val name = "calibration-${UUID.randomUUID()}.db"
        fun withDatabase(block: (RexyDatabase) -> Unit) {
            val db = Room.databaseBuilder(app, RexyDatabase::class.java, name)
                .addMigrations(RexyDatabase.MIGRATION_10_11, RexyDatabase.MIGRATION_11_12).build()
            try { block(db) } finally { db.close() }
        }
        try {
            // Recreate just the table that differs from v10 in a disposable database.
            withDatabase { db ->
                val sqlite = db.openHelper.writableDatabase
                sqlite.execSQL("DROP TABLE lyrics_timing")
                sqlite.execSQL("CREATE TABLE lyrics_timing (songKey TEXT NOT NULL PRIMARY KEY, offsetMs INTEGER NOT NULL)")
                sqlite.execSQL("INSERT INTO lyrics_timing VALUES (?, 300)", arrayOf(entry.songKey))
                sqlite.version = 10
            }
            withDatabase { db ->
                assertEquals(entry.copy(calibration = null), db.lyricsTiming().find(entry.songKey))
                db.lyricsTiming().put(entry)
            }
            withDatabase { db -> assertEquals(entry, db.lyricsTiming().find(entry.songKey)) }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test fun portableBackupAndLegacyOffset() = runBlocking<Unit> {
        val db = RexyDatabase.create(app)
        val file = File.createTempFile("timing", ".rexybackup", app.cacheDir)
        val uri = Uri.fromFile(file)
        db.lyricsTiming().put(entry)
        RexyBackupExporter.export(app, uri)
        val preview = RexyBackupRestorer.inspect(app, uri)
        assertTrue(entry in preview.data.timing)
        db.openHelper.writableDatabase.execSQL("DELETE FROM lyrics_timing WHERE songKey = ?", arrayOf(entry.songKey))
        RexyBackupRestorer.restore(app, preview)
        assertEquals(entry, db.lyricsTiming().find(entry.songKey))
        val old = JSONObject(file.readText()).put("version", 3)
        val rows = old.getJSONArray("lyricsTiming")
        repeat(rows.length()) { rows.getJSONObject(it).remove("calibration") }
        file.writeText(old.toString())
        assertTrue(entry.copy(calibration = null) in RexyBackupRestorer.inspect(app, uri).data.timing)
    }

    @Test fun calibratedMomentAndSeekAgree() {
        val corrected = source.timedLines(marks, 400, 150000)
        var seek: Long? = null
        var moment: MomentSelection? = null
        compose.setContent {
            RexyTheme {
                SyncedLyrics(
                    lines = corrected, positionMs = 77100, onSeek = { seek = it },
                    captureMoment = { MomentSelection(it.timeMs, it.text) },
                    onSaveMoment = { moment = it }, modifier = Modifier.fillMaxSize()
                )
            }
        }
        compose.onNodeWithText("Chorus").performTouchInput { longClick() }
        compose.onNodeWithText("Save moment").performClick()
        compose.runOnIdle { assertEquals(MomentSelection(77100, "Chorus"), moment) }
        compose.onNodeWithText("Chorus").performClick()
        compose.runOnIdle { assertEquals(77100L, seek) }
    }

    @Test fun exportedFileUsesPlaybackTimesOnce() = runBlocking<Unit> {
        val lines = source.timedLines(marks, 400, 150000)
        val file = File.createTempFile("calibrated", ".lrc", app.cacheDir)
        val song = LocalSong(1, "Song", "Artist", 150000, Uri.fromFile(file))
        val document = LyricsFileExporter.prepare(app, song, lines)
        LyricsFileExporter.write(app, Uri.fromFile(file), document)
        assertEquals(lines, LyricsRepository.parseLrc(file.readText()))
    }

    @Test fun previewSeekAndApplyInLight() = exerciseSheet(dark = false)
    @Test fun previewSeekAndApplyInDark() = exerciseSheet(dark = true)

    private fun exerciseSheet(dark: Boolean) {
        val position = mutableLongStateOf(22000L)
        val open = mutableStateOf(true)
        val saved = mutableStateOf<LyricsCalibration?>(null)
        var writes = 0
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                val surface = MaterialTheme.colorScheme.surface
                if (open.value) LyricsCalibrationSheet(
                    source, saved.value, 300, remember { mutableStateOf(surface) },
                    position, 150000, { position.longValue }, false, {},
                    { position.longValue = it }, { saved.value = it; writes++ }, { open.value = false }
                )
            }
        }
        fun tap(text: String) = compose.onNodeWithText(text).performClick()
        fun preview() {
            compose.runOnIdle { open.value = true; position.longValue = 22000 }
            tap("First verse")
            tap("Mark now")
            tap("Last verse")
            tap("Mark now")
            compose.onNodeWithText("Move past the first mark, then mark the later line.").assertExists()
            compose.runOnIdle { position.longValue = 132000 }
            tap("Mark now")
            tap("Chorus")
            compose.runOnIdle { assertEquals(77000L, position.longValue) }
        }
        preview()
        tap("Cancel")
        compose.waitUntil(5000) { !open.value }
        assertEquals(0, writes)
        preview()
        tap("Apply")
        compose.waitUntil(5000) { !open.value }
        assertEquals(marks, saved.value)
        compose.runOnIdle { open.value = true }
        tap("Reset calibration")
        tap("Chorus")
        compose.runOnIdle { assertEquals(60300L, position.longValue) }
        tap("Reset")
        compose.waitUntil(5000) { !open.value }
        assertNull(saved.value)
        assertEquals(2, writes)
    }
}
