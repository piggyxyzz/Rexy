package com.rex.rexy.playback

import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.ListeningBehavior
import com.rex.rexy.data.local.ListeningCheckpoint
import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.ListeningSessionJournal
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.lang.reflect.Proxy
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ListeningSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val song = ListeningSong("key", "Title", "Artist", "Album", 120_000)
    private val playback = ListeningCheckpoint("session", song, 100_000, 12_000)

    @Test
    fun migrationKeepsExistingRowsAndLeavesSessionIdentityUnknown() {
        val name = "listening-migration-${UUID.randomUUID()}.db"
        try {
            createPreviousDatabase(name, 13) { db ->
                db.execSQL("INSERT INTO play_events VALUES (41, 'legacy', 'Title', 'Artist', 'Album', 120000, 100, 7000, 1)")
            }
            Room.databaseBuilder(app, RexyDatabase::class.java, name)
                .addMigrations(RexyDatabase.MIGRATION_13_14, RexyDatabase.MIGRATION_14_15).build().useDatabase { db ->
                    assertEquals(
                        PlayEvent(41, "legacy", "Title", "Artist", "Album", 120_000, 100, 7_000, true),
                        db.playEvents().readAllForBackup().single()
                    )
                    assertTrue(db.listeningCheckpoints().all().isEmpty())
                    ListeningSessionJournal(db).write(playback.copy(completed = false))
                    assertEquals(listOf(null, "session"), db.playEvents().readAllForBackup().map { it.sessionId })
                }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test
    fun phaseOneMigrationPreservesSessionIdsAndLeavesBehaviorUnknown() {
        val name = "listening-phase-one-${UUID.randomUUID()}.db"
        try {
            createPreviousDatabase(name, 14) { db ->
                db.execSQL("""
                    INSERT INTO play_events (id, songKey, title, artist, album, durationMs, startedAtMs, listenedMs, completed, sessionId)
                    VALUES (41, 'legacy', 'Title', 'Artist', 'Album', 120000, 100, 7000, 1, 'phase-one')
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO listening_checkpoints (sessionId, songKey, title, artist, album, durationMs, startedAtMs, listenedMs)
                    VALUES ('pending', 'legacy', 'Title', 'Artist', 'Album', 120000, 200, 8000)
                """.trimIndent())
            }
            Room.databaseBuilder(app, RexyDatabase::class.java, name)
                .addMigrations(RexyDatabase.MIGRATION_14_15).build().useDatabase { db ->
                    ListeningSessionJournal(db).recover()
                    val events = db.playEvents().readAllForBackup()
                    assertEquals(listOf("phase-one", "pending"), events.map { it.sessionId })
                    assertEquals(listOf(7_000L, 8_000L), events.map { it.listenedMs })
                    assertTrue(events.all { it.behavior == null })
                }
        } finally {
            app.deleteDatabase(name)
        }
    }

    private fun createPreviousDatabase(name: String, version: Int, seed: (SQLiteDatabase) -> Unit) {
        val old = instrumentation.context.assets
            .open("com.rex.rexy.data.local.RexyDatabase/$version.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = app.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            val entities = old.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = old.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) db.execSQL(setup.getString(index))
            db.version = version
            seed(db)
        }
    }

    @Test
    fun reopenRecoversOnlyPersistedTimeAndNeverDuplicatesFinalEvents() {
        val name = "listening-recovery-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(app, RexyDatabase::class.java, name).build()
        val stagedFinal = playback.copy(sessionId = "finished", startedAtMs = 200_000, listenedMs = 110_000, completed = true)
        val short = playback.copy(sessionId = "short", listenedMs = 4_000)
        val measured = playback.copy(behavior = ListeningBehavior(ListeningDepth.PARTIAL, uniqueHeardMs = 9_000,
            lastPositionMs = 9_000, startReason = ListeningStart.MANUAL_SELECTION, interruptionCount = 1))
        try {
            open().useDatabase { db ->
                val journal = ListeningSessionJournal(db)
                journal.write(measured.copy(listenedMs = 8_000))
                journal.write(measured)
                journal.write(short)
                val sqlite = db.openHelper.writableDatabase
                sqlite.execSQL("""
                    CREATE TRIGGER fail_event_insert BEFORE INSERT ON play_events
                    BEGIN SELECT RAISE(ABORT, 'Temporary write failure'); END
                """.trimIndent())
                assertThrows(Exception::class.java) { journal.write(stagedFinal) }
                assertEquals(stagedFinal, db.listeningCheckpoints().all().single { it.sessionId == "finished" })
                sqlite.execSQL("DROP TRIGGER fail_event_insert")
                assertEquals(0, db.playEvents().count())
            }

            open().useDatabase { db ->
                val journal = ListeningSessionJournal(db)
                journal.recover()
                journal.recover()
                journal.write(stagedFinal)
                journal.write(playback.copy(listenedMs = 15_000))
                val (interrupted, finished) = db.playEvents().readAllForBackup()
                assertEquals("session", interrupted.sessionId)
                assertEquals(12_000L, interrupted.listenedMs)
                assertFalse(interrupted.completed)
                assertEquals(measured.behavior?.copy(endReason = ListeningEnd.INTERRUPTED), interrupted.behavior)
                assertNull(finished.behavior)
                assertEquals("finished", finished.sessionId)
                assertEquals(110_000L, finished.listenedMs)
                assertTrue(finished.completed)
                assertEquals(2, db.playEvents().count())
                assertTrue(db.listeningCheckpoints().all().isEmpty())
                val stats = runBlocking { db.playEvents().observeListeningSummaries().first().single() }
                assertEquals(122_000L, stats.totalListenedMs)
                assertEquals(1, stats.meaningfulPlayCount)
                assertEquals(1, stats.partialCount)
                assertEquals(9_000L, stats.maxSessionCoverageMs)
                assertNull(stats.lastMeaningfulListenAtMs)
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test
    fun savedSamplesStayOutOfRecommendationInputs() = runBlocking<Unit> {
        Room.inMemoryDatabaseBuilder(app, RexyDatabase::class.java).build().useDatabase { db ->
            val journal = ListeningSessionJournal(db)
            val now = System.currentTimeMillis()
            journal.write(playback.copy(startedAtMs = now, completed = false, listenedMs = 2_000,
                behavior = ListeningBehavior(ListeningDepth.SAMPLE, uniqueHeardMs = 2_000)))
            journal.write(playback.copy(sessionId = "substantial", startedAtMs = now - 35_000,
                listenedMs = 30_000, completed = false, behavior = ListeningBehavior(ListeningDepth.SUBSTANTIAL)))
            journal.write(playback.copy(sessionId = "unheard-sample", song = song.copy(songKey = "unheard"),
                startedAtMs = now, listenedMs = 3_000, completed = false,
                behavior = ListeningBehavior(ListeningDepth.SAMPLE)))
            val events = db.playEvents()
            assertEquals(3, events.readAllForBackup().size)
            val discover = events.observeListeningSummaries().first().single { it.songKey == song.songKey }
            assertEquals(song.songKey, discover.songKey)
            assertEquals(now - 35_000, discover.lastRecommendationExposureStartedAtMs)
            assertEquals(now, discover.lastExposureAtMs)
            assertEquals(1, discover.sampleCount)
            assertEquals(1, discover.meaningfulPlayCount)
            assertEquals("substantial", events.recentForMixes(0, now + 1, 1).single().sessionId)
            assertTrue(events.observeMostPlayed(0).first().isEmpty())
        }
    }

    @Test
    fun listenerSeparatesTransitionsAndFinalizesTheSleepTimerBoundary() {
        instrumentation.runOnMainSync {
            var now = 0L
            var current: MediaItem? = null
            var playing = false
            var position = 0L
            var onSkip: (() -> Unit)? = null
            val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
                when (method.name) {
                    "getApplicationLooper" -> Looper.getMainLooper()
                    "getCurrentMediaItem" -> current
                    "isPlaying" -> playing
                    "getContentPosition" -> position
                    "seekToNextMediaItem" -> requireNotNull(onSkip).invoke().let { null }
                    else -> error("Unexpected player call ${method.name}")
                }
            } as Player
            fun item(id: String, snapshot: ListeningSong, start: ListeningStart) = MediaItem.Builder().setMediaId(id)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(snapshot.title).setArtist(snapshot.artist)
                    .setAlbumTitle(snapshot.album).setExtras(Bundle().apply {
                        putListeningSong(snapshot)
                        putListeningStart(start)
                    }).build())
                .build()
            val writes = mutableListOf<ListeningCheckpoint>()
            val tracker = PlayEventTracker(player, ListenAccumulator({ now }, { 1_000_000 + now }), writes::add)
            val a = item("1", song, ListeningStart.MANUAL_SELECTION)
            val bSong = song.copy(songKey = "second-key", title = "Second", durationMs = 80_000)
            val b = item("2", bSong, ListeningStart.QUEUE_START)
            fun transition(item: MediaItem, reason: Int) {
                current = item
                position = 0
                tracker.onMediaItemTransition(item, reason)
            }
            fun playing(value: Boolean) {
                playing = value
                tracker.onIsPlayingChanged(value)
            }
            try {
                transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                assertTrue(writes.isEmpty())
                playing(true)
                val initial = writes.single()
                assertEquals(song, initial.song)
                assertNull(initial.completed)
                now += 6_000
                playing(false)
                now += 20_000
                playing(true)
                val old = Player.PositionInfo(null, 0, a, null, 0, 6_000, 6_000, -1, -1)
                val seek = Player.PositionInfo(null, 0, a, null, 0, 8_000, 8_000, -1, -1)
                position = 8_000
                tracker.onPositionDiscontinuity(old, seek, Player.DISCONTINUITY_REASON_SEEK)
                now += 7_000
                transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                now += 9_000
                transition(b, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                now += 4_000
                position = 4_000
                tracker.onPlaybackStateChanged(Player.STATE_BUFFERING)
                tracker.onPlaybackSuppressionReasonChanged(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
                playing(false)
                now += 20_000
                playing(true)
                now += 6_000
                position = 10_000
                onSkip = { transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) }
                ListeningCommandPlayer(player, tracker).seekToNextMediaItem()
                now += 8_000
                transition(b, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
                now += 7_000
                transition(b, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                now += 11_000
                playing = false
                tracker.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
                tracker.onIsPlayingChanged(false)
                tracker.onPlaybackStateChanged(Player.STATE_ENDED)
                playing(true)
                now += 12_000
                tracker.flush()
            } finally {
                tracker.flush()
            }
            val finished = writes.filter { it.completed != null }
            assertEquals(listOf(13_000L, 9_000L, 10_000L, 8_000L, 7_000L, 11_000L, 12_000L), finished.map { it.listenedMs })
            assertEquals(listOf(true, true, false, false, false, true, false), finished.map { it.completed })
            assertEquals(listOf(song, song, bSong, song, bSong, bSong, bSong), finished.map { it.song })
            assertEquals(writes.first().sessionId, finished.first().sessionId)
            assertNotEquals(finished[5].sessionId, finished[6].sessionId)
            assertEquals(finished.size, finished.map { it.sessionId }.distinct().size)
            assertEquals(listOf(ListeningStart.MANUAL_SELECTION, ListeningStart.AUTOMATIC_REPEAT, ListeningStart.AUTOMATIC_QUEUE,
                ListeningStart.MANUAL_SKIP, ListeningStart.MANUAL_SELECTION, ListeningStart.QUEUE_START,
                ListeningStart.MANUAL_REPLAY), finished.map { it.behavior?.startReason })
            assertEquals(listOf(ListeningEnd.NATURAL_END, ListeningEnd.NATURAL_END, ListeningEnd.MANUAL_SKIP,
                ListeningEnd.MANUAL_SELECTION, ListeningEnd.QUEUE_CHANGE, ListeningEnd.NATURAL_END, ListeningEnd.SHUTDOWN),
                finished.map { it.behavior?.endReason })
            assertEquals(listOf(0, 0, 1, 0, 0, 0, 0), finished.map { it.behavior?.interruptionCount })
        }
    }
}

private inline fun <T> RexyDatabase.useDatabase(block: (RexyDatabase) -> T): T =
    Closeable(::close).use { block(this) }
