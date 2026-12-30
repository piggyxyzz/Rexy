package com.rex.rexy.playback

import android.content.ContentUris
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.IntentFilter
import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.os.PowerManager
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.connect.ConnectPlayback
import com.rex.rexy.data.local.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MemoryRadioPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun serviceEnforcesClipsAndRestoresOrdinaryTransport() = runBlocking<Unit> {
        check(app.packageName == "com.rex.rexy.instrumented")
        if (!app.hasMusicReadPermission()) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        val fixtures = mutableListOf<Uri>()
        fun fixture(): LocalSong {
            val uri = publishSilence(app)
            fixtures += uri
            return requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
        }
        val controller = withContext(Dispatchers.Main) { RexyPlaybackController(app) }
        val connect = ConnectPlayback(app)
        suspend fun remote(operation: String, args: JSONObject = JSONObject()) =
            connect.request(operation, args, JSONObject()) { true }.getJSONObject("state")
        suspend fun until(test: () -> Boolean) = withContext(Dispatchers.Main) {
            withTimeout(15000) { while (!test()) delay(30) }
        }
        val db = RexyDatabase.create(app)
        try {
            val identical = List(2) {
                val uri = com.rex.rexy.data.metadata.MetadataCorrectionTest.installFixture(app, "flac")
                fixtures += uri
                requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
            }
            assertEquals(identical.first().stableKey, identical.last().stableKey)
            SongMemoryStore.add(app, identical.first(), "Ambiguous", 1000)
            val firstInQueue = fixture()
            val ordinary = fixture()
            val source = fixture()
            val missing = fixture()
            SongMemoryStore.add(app, missing, "", 2000)
            app.contentResolver.delete(fixtures.removeAt(fixtures.lastIndex), null, null)
            SongMemoryStore.add(app, source, "Just a note")
            val older = SongMemoryStore.add(app, source, "Outro", 59900)
            val newer = SongMemoryStore.add(app, source, "Middle", 30000)
            withContext(Dispatchers.Main) {
                controller.playCollectionTrack(null, ordinary, listOf(firstInQueue, ordinary))
            }
            until { controller.state.value.isPlaying && controller.state.value.durationMs > 0 }
            remote("pause")
            withContext(Dispatchers.Main) {
                val service = requireNotNull(RexyPlaybackService.instance)
                val player = requireNotNull(RexyPlaybackService.connectPlayer)
                val pending = async(start = CoroutineStart.UNDISPATCHED) { service.startMemoryRadio() }
                assertFalse(pending.isCompleted)
                player.pause()
                pending.await()
                assertFalse(player.playWhenReady)
                assertFalse(requireNotNull(player.currentMediaItem).isMemorySegment)
            }
            remote("seek", JSONObject().put("position_ms", 4321))
            remote("shuffle", JSONObject().put("enabled", true))
            remote("repeat", JSONObject().put("mode", "all"))
            withContext(Dispatchers.Main) { requireNotNull(RexyPlaybackService.instance).startMemoryRadio() }
            until { controller.state.value.memorySegment?.memoryId == newer.id && controller.state.value.isPlaying }
            assertEquals(2, controller.state.value.queue.size)
            remote("pause")
            withContext(Dispatchers.Main) {
                val service = requireNotNull(RexyPlaybackService.instance)
                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                    service.startMemoryRadio("test:replacement", listOf(older.id))
                }
                assertFalse(pending.isCompleted)
                controller.seekTo(987)
                pending.await()
                val player = requireNotNull(RexyPlaybackService.connectPlayer)
                assertEquals(newer.id, player.currentMediaItem?.memorySegment()?.memoryId)
                assertEquals(987L, player.currentPosition)
                assertFalse(player.playWhenReady)
            }
            remote("seek", JSONObject().put("position_ms", 1234))
            val status = remote("status")
            assertEquals(newer.id, status.getString("memory_id"))
            assertEquals("memory_radio", status.getString("playback_mode"))
            assertEquals(source.id.toString(), status.getJSONObject("track").getString("id"))
            assertEquals(26234L, status.getLong("source_position_ms"))
            assertEquals(15000L, status.getLong("duration_ms"))
            assertFalse(status.getBoolean("shuffle"))
            assertEquals("off", status.getString("repeat"))
            until { controller.lyricPosition(source) == 26234L }
            withContext(Dispatchers.Main) {
                assertNull(controller.lyricPosition(ordinary))
                assertEquals(1, controller.skipNext())
                assertEquals(0, controller.skipPrevious())
            }
            remote("play")
            until { controller.state.value.isPlaying }
            val hold = withContext(Dispatchers.Main) { requireNotNull(controller.startPlaybackFadeHold()) }
            until { RexyManualFade.state.value.gain < 0.9f }
            withContext(Dispatchers.Main) { controller.releasePlaybackFadeHold(hold) }
            assertTrue(remote("status").getBoolean("play_when_ready"))
            val audio = app.getSystemService(AudioManager::class.java)
            val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setOnAudioFocusChangeListener { }.build()
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(focus))
            try {
                until { !controller.state.value.isPlaying }
            } finally {
                audio.abandonAudioFocusRequest(focus)
            }
            remote("pause")
            remote("seek", JSONObject().put("position_ms", 14800))
            val power = app.getSystemService(PowerManager::class.java)
            val wasInteractive = power.isInteractive
            fun powerKey(key: String) {
                instrumentation.uiAutomation.executeShellCommand("input keyevent $key").close()
            }
            try {
                if (wasInteractive) powerKey("KEYCODE_SLEEP")
                until { !power.isInteractive }
                remote("play")
                until { controller.state.value.memorySegment?.memoryId == older.id }
            } finally {
                if (wasInteractive) powerKey("KEYCODE_WAKEUP")
            }
            assertEquals(listOf(firstInQueue, ordinary).map { it.id.toString() }, db.playback().readQueue().map { it.mediaId })
            assertEquals(1, db.playback().readCheckpoint()?.currentIndex)
            assertEquals(4321L, db.playback().readCheckpoint()?.positionMs)
            until { RexyPlaybackService.connectPlayer?.playbackState == Player.STATE_ENDED && !controller.state.value.isPlaying }
            assertFalse(db.playEvents().readAllForBackup().any { it.songKey == source.stableKey })
            assertFalse(ListeningHistoryStore.songs.value.any { it.uri == source.uri })
            withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
            until { controller.state.value.song?.uri == ordinary.uri && controller.state.value.durationMs > 0 }
            assertEquals(1, controller.state.value.currentIndex)
            assertEquals(listOf(firstInQueue.uri, ordinary.uri), controller.state.value.queue.map { it.song?.uri })
            val restored = remote("status")
            assertEquals(4321L, restored.getLong("position_ms"))
            assertFalse(restored.getBoolean("play_when_ready"))
            assertTrue(restored.getBoolean("shuffle"))
            assertEquals("all", restored.getString("repeat"))

            SongMemoryStore.delete(app, older)
            withContext(Dispatchers.Main) { requireNotNull(RexyPlaybackService.instance).startMemoryRadio() }
            until { controller.state.value.queue.size == 1 && controller.state.value.memorySegment?.memoryId == newer.id }
            until { RexyPlaybackService.connectPlayer?.playbackState == Player.STATE_READY }
            withContext(Dispatchers.Main) {
                RexySleepTimer.startAtEndOfSong()
                controller.seekTo(14900)
            }
            until { !RexySleepTimer.state.value.active && !controller.state.value.isPlaying }
            withContext(Dispatchers.Main) {
                controller.playOrPause(source, listOf(source))
            }
            until { controller.state.value.memorySegment == null && controller.state.value.song?.uri == source.uri &&
                controller.state.value.isPlaying }
            withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
            assertEquals(source.uri, controller.state.value.song?.uri)
        } finally {
            connect.close()
            withContext(Dispatchers.Main) {
                RexyPlaybackService.connectPlayer?.pause()
                RexyPlaybackService.connectPlayer?.stop()
                controller.release()
                app.stopService(Intent(app, RexyPlaybackService::class.java))
            }
            withTimeout(10000) {
                while (withContext(Dispatchers.Main) { RexyPlaybackService.instance != null }) {
                    app.stopService(Intent(app, RexyPlaybackService::class.java))
                    delay(100)
                }
            }
            fixtures.forEach { app.contentResolver.delete(it, null, null) }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun unplugPausesTheClipAndAChangedSourceFailsBeforePlayback() = runBlocking<Unit> {
        if (!app.hasMusicReadPermission()) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        val media = publishSilence(app)
        val receiver = kotlinx.coroutines.CompletableDeferred<BroadcastReceiver>()
        val observedContext = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun registerReceiver(value: BroadcastReceiver?, filter: IntentFilter): Intent? {
                if (value != null && filter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) receiver.complete(value)
                return super.registerReceiver(value, filter)
            }
        }
        val player = withContext(Dispatchers.Main) { createPlaybackPlayer(observedContext) }
        try {
            val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
            val memory = SongMemoryStore.add(app, song, "", 12000)
            val moments = MemoryRadioCatalog.get(app).forPlayback(listOf(memory.id))
            val source = memoryRadioSources(app, DEFAULT_MEMORY_RADIO_ID, moments).single()
            withContext(Dispatchers.Main) {
                player.setMediaSource(source)
                player.prepare()
                player.play()
                withTimeout(10000) { while (!player.isPlaying) delay(25) }
                // Deliver the protected headphone-disconnect event to Media3's actual registered receiver.
                withTimeout(5000) { receiver.await() }.onReceive(observedContext, Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
                withTimeout(5000) { while (player.playWhenReady) delay(25) }
                player.stop()
            }
            // Re-tag only this test's file after constructing the source.
            val changed = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "changed-${System.nanoTime()}.wav")
            }
            check(app.contentResolver.update(media, changed, null, null) == 1)
            withContext(Dispatchers.Main) {
                player.setMediaSource(source)
                player.prepare()
                withTimeout(20000) { while (player.playerError == null) delay(40) }
                assertFalse(player.isPlaying)
            }
        } finally {
            withContext(Dispatchers.Main) { player.release() }
            app.contentResolver.delete(media, null, null)
        }
    }
}
