package com.rex.rexy.playback

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Process
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MemoryRadioRestartTest {
    // Run save and reopen in separate isolated instrumentation processes, retaining the test APKs between them.
    @Test fun coldRestartRestoresOnlyThePausedOrdinaryQueue() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("radioRestartPhase")
        assumeTrue(phase == "save" || phase == "reopen")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        check(app.packageName == "com.rex.rexy.instrumented")
        val marker = File(app.filesDir, "memory-radio-restart")
        if (!app.hasMusicReadPermission()) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        val controller = withContext(Dispatchers.Main) { RexyPlaybackController(app) }
        if (phase == "save") {
            val uri = publishSilence(app)
            val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
            SongMemoryStore.add(app, song, "Temporary queue", 40000)
            withContext(Dispatchers.Main) {
                controller.playCollection(listOf(song))
                withTimeout(15000) { controller.state.first { it.isPlaying && it.durationMs > 0 } }
                val player = requireNotNull(RexyPlaybackService.connectPlayer)
                player.pause()
                player.seekTo(2387)
                player.repeatMode = Player.REPEAT_MODE_ALL
                player.shuffleModeEnabled = true
                requireNotNull(RexyPlaybackService.instance).startMemoryRadio()
                withTimeout(10000) { controller.state.first { it.memorySegment != null && it.isPlaying } }
            }
            marker.writeText("$uri\n${Process.myPid()}\n${song.id}")
        } else {
            val (uri, previousPid, songId) = marker.readLines()
            try {
                assertNotEquals(previousPid.toInt(), Process.myPid())
                val restored = withTimeout(15000) { controller.state.first { it.durationMs > 0 } }
                assertNull(restored.memorySegment)
                assertEquals(songId.toLong(), restored.song?.id)
                assertEquals(2387L, restored.positionMs)
                withContext(Dispatchers.Main) {
                    val player = requireNotNull(RexyPlaybackService.connectPlayer)
                    assertFalse(player.playWhenReady)
                    assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
                    assertTrue(player.shuffleModeEnabled)
                }
            } finally {
                withContext(Dispatchers.Main) {
                    controller.release()
                    app.stopService(Intent(app, RexyPlaybackService::class.java))
                }
                app.contentResolver.delete(Uri.parse(uri), null, null)
                marker.delete()
            }
        }
    }
}
