package com.rex.rexy.data.backup

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.readCachedListeningSummaries
import java.io.File
import java.util.concurrent.Callable
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LargeListeningHistoryTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val title = "Phase 5 synthetic history " + "x".repeat(60)
    private val key = SongKey.of(title, "Synthetic artist", "Synthetic album", 120_000)
    private val count = 110_000
    private val now = System.currentTimeMillis()
    private val day = 86_400_000L

    @Test
    fun largeBackupRoundTripsAndRepeatedRestoreIsIdempotent() = runBlocking<Unit>(Dispatchers.IO) {
        check(app.packageName == "com.rex.rexy.instrumented")
        val db = RexyDatabase.create(app)
        val archive = File.createTempFile("phase5-large-", ".rexybackup", app.cacheDir)
        val sqlite = db.openHelper.writableDatabase
        fun clearFixture() = sqlite.execSQL("DELETE FROM play_events WHERE songKey = ?", arrayOf(key))
        try {
            clearFixture()
            seed(sqlite)
            val started = SystemClock.elapsedRealtime()
            Log.i("RexyPhase5", "Seeded large backup fixture")
            val backup = RexyBackupExporter.export(app, Uri.fromFile(archive))
            val exported = SystemClock.elapsedRealtime()
            Log.i("RexyPhase5", "Exported large backup in ${exported - started} ms")
            assertTrue(backup.bytes > 16L * 1024 * 1024)
            RexyBackupRestorer.inspect(app, Uri.fromFile(archive)).use { preview ->
                val inspected = SystemClock.elapsedRealtime()
                Log.i("RexyPhase5", "Inspected large backup in ${inspected - exported} ms")
                assertTrue(preview.counts.getValue("Listening events") >= count)
                clearFixture()
                // Confirm restore consumes the validated private snapshot.
                archive.writeText("source changed after preview")
                RexyBackupRestorer.restore(app, preview)
                val restored = SystemClock.elapsedRealtime()
                Log.i("RexyPhase5", "Restored large backup in ${restored - inspected} ms")
                assertEquals(count, fixtureCount(sqlite))
                RexyBackupRestorer.restore(app, preview)
                assertEquals(count, fixtureCount(sqlite))
                Log.i("RexyPhase5", "events=$count bytes=${backup.bytes} exportMs=${exported - started} " +
                    "inspectMs=${inspected - exported} restoreMs=${restored - inspected} " +
                    "repeatRestoreMs=${SystemClock.elapsedRealtime() - restored}")
            }
        } finally {
            clearFixture()
            archive.delete()
        }
    }

    @Test
    fun invalidGeneratedBackupPreservesDestination() = runBlocking<Unit>(Dispatchers.IO) {
        check(app.packageName == "com.rex.rexy.instrumented")
        val db = RexyDatabase.create(app)
        val id = db.playEvents().insert(event(now).copy(sessionId = "invalid-fixture-session"))
        val file = File.createTempFile("phase5-existing-", ".rexybackup", app.cacheDir)
        try {
            file.writeText("existing destination")
            try {
                RexyBackupExporter.export(app, Uri.fromFile(file))
                fail("Expected backup validation to reject the fixture")
            } catch (_: IllegalArgumentException) {
                assertEquals("existing destination", file.readText())
            }
        } finally {
            db.openHelper.writableDatabase.execSQL("DELETE FROM play_events WHERE id = ?", arrayOf(id))
            file.delete()
        }
    }

    @Test
    fun cachedLifetimeSummaryMatchesRawAcrossWritesRolloverAndClockRollback() = runBlocking<Unit>(Dispatchers.IO) {
        val name = "phase5-summary-${UUID.randomUUID()}.db"
        val db = Room.databaseBuilder(app, RexyDatabase::class.java, name).build()
        try {
            val sqlite = db.openHelper.writableDatabase
            seed(sqlite)
            val dao = db.playEvents()
            val legacyAlias = event(now - 365 * day + 1).copy(sessionId = "91a50000-0000-4000-8000-000000f00001")
            val modern = event(now - 365 * day + 51).copy(sessionId = "91a50000-0000-4000-8000-000000000033")
            val mergeStart = SystemClock.elapsedRealtimeNanos()
            repeat(2) {
                assertEquals(ListeningEventMerge(0, 2), db.runInTransaction(Callable {
                    mergeListeningEvents(db, false) { consume ->
                        consume(legacyAlias)
                        consume(modern)
                    }
                }))
            }
            val smallMergeMs = (SystemClock.elapsedRealtimeNanos() - mergeStart) / 2_000_000.0
            val boundary = now - Math.floorMod(now, day)
            val current = event(boundary + 1)
            val future = event(boundary + day + 1)
            dao.insert(current)
            dao.insert(future)
            fun cached(at: Long) = db.runInTransaction(Callable { db.readCachedListeningSummaries(at).single() })

            val rawStart = SystemClock.elapsedRealtimeNanos()
            val raw = dao.observeListeningSummaries().first().single()
            val rawMs = (SystemClock.elapsedRealtimeNanos() - rawStart) / 1_000_000.0
            val coldStart = SystemClock.elapsedRealtimeNanos()
            assertEquals(raw, cached(now))
            val coldMs = (SystemClock.elapsedRealtimeNanos() - coldStart) / 1_000_000.0
            val warm = List(7) {
                val before = SystemClock.elapsedRealtimeNanos()
                assertEquals(raw, cached(now))
                (SystemClock.elapsedRealtimeNanos() - before) / 1_000_000.0
            }.sorted()[3]
            val inserted = event(boundary - 2)
            val row = dao.insert(inserted)
            assertEquals(raw.recordedSessionCount + 1, cached(now).recordedSessionCount)
            dao.updateSession(inserted.copy(id = row, listenedMs = 2_000))
            assertEquals(raw.meaningfulPlayCount, cached(now).meaningfulPlayCount)
            sqlite.execSQL("DELETE FROM play_events WHERE id = ?", arrayOf(row))
            assertEquals(raw, cached(now))
            assertEquals(raw.recordedSessionCount + 1, cached(boundary + day + 2).recordedSessionCount)
            assertEquals(raw, cached(now))
            Log.i("RexyPhase5", "events=$count rawMs=$rawMs coldMs=$coldMs warmMedianMs=$warm smallMergeMs=$smallMergeMs")
        } finally {
            db.close()
            app.deleteDatabase(name)
        }
    }

    private fun seed(db: SupportSQLiteDatabase) {
        db.execSQL("""
            WITH RECURSIVE fixture(i) AS (VALUES(1) UNION ALL SELECT i + 1 FROM fixture WHERE i < ?)
            INSERT INTO play_events (songKey, title, artist, album, durationMs, startedAtMs, listenedMs, completed, sessionId)
            SELECT ?, ?, 'Synthetic artist', 'Synthetic album', 120000, ? + i, 35000, 0,
                CASE WHEN i <= 50 THEN NULL ELSE printf('91a50000-0000-4000-8000-%012x', i) END
            FROM fixture
        """.trimIndent(), arrayOf<Any>(count, key, title, now - 365 * day))
    }

    private fun fixtureCount(db: SupportSQLiteDatabase) =
        db.query(androidx.sqlite.db.SimpleSQLiteQuery("SELECT COUNT(*) FROM play_events WHERE songKey = ?", arrayOf(key))).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun event(started: Long) = PlayEvent(songKey = key, title = title, artist = "Synthetic artist",
        album = "Synthetic album", durationMs = 120_000, startedAtMs = started, listenedMs = 35_000, completed = false)
}
