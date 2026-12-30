package com.rex.rexy.data.backup

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.ListeningBehavior
import com.rex.rexy.data.local.ListeningCheckpoint
import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.PlayEventStore
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongKey
import java.io.File
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ListeningBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = SongKey.of("Test Song", "Test Artist", "Test Album", 120_000)
    private val event = PlayEvent(songKey = key, title = "Test Song", artist = "Test Artist", album = "Test Album",
        durationMs = 120_000, startedAtMs = 10_000, listenedMs = 35_000, completed = false)

    @Test fun cancellationOnReturnFromIoDeletesOnlyTheUndeliveredPreview() = runBlocking<Unit> {
        val backup = File.createTempFile("preview-source-", ".rexybackup", app.cacheDir)
        val uri = Uri.fromFile(backup)
        fun archives() = app.cacheDir.listFiles().orEmpty().filter {
            it.name.startsWith("rexy-preview-") && it.extension == "json"
        }.toSet()
        val dispatched = Channel<Runnable>(Channel.UNLIMITED)
        val caller = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                check(dispatched.trySend(block).isSuccess)
            }
        }

        try {
            RexyBackupExporter.export(app, uri)
            val sourceSize = backup.length()
            RexyBackupRestorer.inspect(app, uri).use {
                val before = archives()
                var delivered = false
                val inspection = launch(caller) {
                    RexyBackupRestorer.inspect(app, uri).use { delivered = true }
                }
                withTimeout(30_000) { dispatched.receive() }.run()
                val returning = withTimeout(30_000) { dispatched.receive() }
                try {
                    assertEquals(1, (archives() - before).size)
                } finally {
                    inspection.cancel()
                    returning.run()
                    inspection.join()
                }
                assertTrue(!delivered)
                assertEquals(before, archives())
                assertTrue(backup.exists())
                assertEquals(sourceSize, backup.length())
            }
        } finally {
            backup.delete()
        }
    }

    @Test
    fun legacyAndIdentifiedBackupsMergeInEitherOrderWithoutDroppingMultiplicity() {
        val db = Room.inMemoryDatabaseBuilder(app, RexyDatabase::class.java).build()
        try {
            val dao = db.playEvents()
            val first = event.copy(sessionId = UUID.randomUUID().toString())
            val second = first.copy(sessionId = UUID.randomUUID().toString())
            fun restore(vararg events: PlayEvent): ListeningEventMerge =
                db.runInTransaction(java.util.concurrent.Callable { mergeListeningEvents(db, events.any { it.sessionId == null }) { consume -> events.forEach(consume) } })

            assertEquals(ListeningEventMerge(2, 0), restore(event, event))
            assertEquals(ListeningEventMerge(0, 2), restore(event, event))
            assertEquals(ListeningEventMerge(0, 2), restore(first, event))
            assertEquals(ListeningEventMerge(0, 2), restore(first, second))
            assertEquals(ListeningEventMerge(0, 2), restore(first.copy(listenedMs = 40_000), second))
            assertEquals(ListeningEventMerge(0, 2), restore(event, event))
            assertEquals(setOf(first.sessionId, second.sessionId), dao.readAllForBackup().map { it.sessionId }.toSet())
            assertTrue(dao.readAllForBackup().all { it.listenedMs == event.listenedMs })
        } finally {
            db.close()
        }
    }

    @Test
    fun failedLegacyPassRollsBackSessionUpgradeAndInsert() {
        val db = Room.inMemoryDatabaseBuilder(app, RexyDatabase::class.java).build()
        try {
            val dao = db.playEvents()
            val original = event.copy(id = dao.insert(event))
            var pass = 0
            val failure = IllegalStateException("Interrupted backup read")
            val result = runCatching {
                db.runInTransaction(java.util.concurrent.Callable {
                    mergeListeningEvents(db, hasLegacy = true) { consume ->
                        if (++pass == 2) {
                            assertTrue(dao.containsSession("ride7"))
                            assertTrue(dao.containsSession("ride8"))
                            throw failure
                        }
                        consume(event.copy(sessionId = "ride7"))
                        consume(event.copy(sessionId = "ride8"))
                        consume(event)
                    }
                })
            }
            assertEquals(failure, result.exceptionOrNull())
            assertEquals(listOf(original), dao.readAllForBackup())
        } finally {
            db.close()
        }
    }

    @Test
    fun localNonUuidSessionSurvivesSafetyBackupAndRepeatedImport() = runBlocking<Unit>(Dispatchers.IO) {
        check(app.packageName == "com.rex.rexy.instrumented")
        val db = RexyDatabase.create(app)
        val dao = db.playEvents()
        val local = event.copy(sessionId = "ride7", behavior = ListeningBehavior(
            ListeningDepth.SUBSTANTIAL, 25_000, 42_000, ListeningStart.MANUAL_REPLAY,
            ListeningEnd.MANUAL_SKIP, 2, 46_000
        ))
        val file = File.createTempFile("session-", ".rexybackup", app.cacheDir)
        val uri = Uri.fromFile(file)
        fun removeFixture() = db.openHelper.writableDatabase.execSQL(
            "DELETE FROM play_events WHERE sessionId = ? AND songKey = ?", arrayOf("ride7", key)
        )
        check(!dao.containsSession("ride7"))
        try {
            RexyBackupExporter.export(app, uri)
            dao.insert(local)
            RexyBackupRestorer.inspect(app, uri).use { preview ->
                RexyBackupRestorer.restore(app, preview)
            }
            RexyBackupExporter.export(app, uri)
            removeFixture()
            RexyBackupRestorer.inspect(app, uri).use { preview ->
                assertEquals(local, preview.readEvents().single { it.sessionId == "ride7" })
                repeat(2) { RexyBackupRestorer.restore(app, preview) }
            }
            assertEquals(local, dao.findSessions(listOf("ride7")).single().copy(id = 0L))
        } finally {
            removeFixture()
            file.delete()
        }
    }

    @Test
    fun fullBackupDrainsFinalEventsAndBothVersionsRead() = runBlocking<Unit>(Dispatchers.IO) {
        val sessionId = UUID.randomUUID().toString()
        val song = ListeningSong(event.songKey, event.title, event.artist, event.album, event.durationMs)
        val behavior = ListeningBehavior(ListeningDepth.SUBSTANTIAL, 25_000, 42_000, ListeningStart.MANUAL_REPLAY,
            ListeningEnd.MANUAL_SKIP, 2, 46_000)
        val final = ListeningCheckpoint(sessionId, song, event.startedAtMs, event.listenedMs, event.completed, behavior)
        val db = RexyDatabase.create(app)
        val backup = File.createTempFile("listening-v8-", ".rexybackup", app.cacheDir)
        val older = File.createTempFile("listening-v1-", ".rexybackup", app.cacheDir)
        val history = File.createTempFile("listening-events-", ".json", app.cacheDir)
        val previews = mutableListOf<RexyBackupRestorer.Preview>()
        try {
            PlayEventStore.record(app, final)
            PlayEventStore.record(app, final)
            RexyBackupExporter.export(app, Uri.fromFile(backup))
            val preview = RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).also(previews::add)
            assertEquals(event.copy(sessionId = sessionId, behavior = behavior), preview.readEvents().single { it.sessionId == sessionId })
            val phaseOne = JSONObject(backup.readText()).put("version", 7)
            val oldEvents = phaseOne.getJSONArray("playEvents")
            for (index in 0 until oldEvents.length()) oldEvents.getJSONObject(index).remove("behavior")
            older.writeText(phaseOne.toString())
            val phaseOnePreview = RexyBackupRestorer.inspect(app, Uri.fromFile(older)).also(previews::add)
            assertEquals(event.copy(sessionId = sessionId), phaseOnePreview.readEvents().single { it.sessionId == sessionId })

            RexyOpenExporter.exportHistory(app, Uri.fromFile(history))
            val historyEvents = JSONObject(history.readText()).getJSONArray("events")
            val exportedSession = (0 until historyEvents.length()).map(historyEvents::getJSONObject)
                .single { it.optString("sessionId") == sessionId }
            assertEquals(25_000L, exportedSession.getJSONObject("behavior").getLong("uniqueHeardMs"))

            val legacyEvent = JSONObject().put("songKey", key).put("title", event.title).put("artist", event.artist)
                .put("album", event.album).put("durationMs", event.durationMs).put("startedAtMs", event.startedAtMs)
                .put("listenedMs", event.listenedMs).put("completed", event.completed)
            val legacy = JSONObject().put("format", "rexy-backup").put("version", 1).put("songKeyVersion", 1)
                .put("createdAtMs", 20_000).put("playEvents", JSONArray().put(legacyEvent))
                .put("warnings", JSONArray()).put("settings", JSONObject()
                    .put("autoFetchLyrics", false).put("keepLyricsScreenAwake", false).put("recentSearches", JSONArray()))
            val counts = JSONObject().put("playEvents", 1)
            for (field in listOf("favorites", "playlists", "playlistTracks", "lyrics", "lyricsTiming", "recentSongs")) {
                counts.put(field, 0)
                legacy.put(field, JSONArray())
            }
            older.writeText(legacy.put("counts", counts).toString())
            val oldPreview = RexyBackupRestorer.inspect(app, Uri.fromFile(older)).also(previews::add)
            assertEquals(event, oldPreview.readEvents().single())
            assertNull(oldPreview.readEvents().single().sessionId)

            db.openHelper.writableDatabase.execSQL("DELETE FROM play_events WHERE sessionId = ?", arrayOf(sessionId))
            RexyBackupRestorer.restore(app, oldPreview)
            RexyBackupRestorer.restore(app, phaseOnePreview)
            RexyBackupRestorer.restore(app, preview)
            RexyBackupRestorer.restore(app, preview)
            assertEquals(1, db.playEvents().readAllForBackup().count { it.songKey == key && it.startedAtMs == event.startedAtMs })
            assertEquals(behavior, db.playEvents().readAllForBackup().single { it.sessionId == sessionId }.behavior)
        } finally {
            previews.forEach { it.close() }
            db.openHelper.writableDatabase.execSQL("DELETE FROM play_events WHERE songKey = ? AND startedAtMs = ?",
                arrayOf(key, event.startedAtMs))
            backup.delete()
            older.delete()
            history.delete()
        }
    }
}

private fun RexyBackupRestorer.Preview.readEvents(): List<PlayEvent> = buildList { forEachEvent { add(it) } }
