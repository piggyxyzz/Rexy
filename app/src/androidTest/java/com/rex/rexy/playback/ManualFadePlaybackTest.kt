package com.rex.rexy.playback

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ManualFadePlaybackTest {
    @Test fun fadePauseResumeCancelSkipAndSleepGainDoNotChangeDeviceVolume() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val deviceVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val clip = File.createTempFile("manual-fade-", ".wav", context.cacheDir)
        // Thirty seconds of silence; the player's gain and transport are tested without audible output.
        val rate = 8_000
        val bytes = rate * 2 * 30
        clip.outputStream().use { output ->
            output.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36 + bytes)
                .put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes).array())
            output.write(ByteArray(bytes))
        }

        try {
            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context).build()
                try {
                    RexyPlaybackGain.attach(player)
                    RexyManualFade.attach(player)
                    player.setMediaItems(listOf(
                        MediaItem.Builder().setMediaId("one").setUri(Uri.fromFile(clip)).build(),
                        MediaItem.Builder().setMediaId("two").setUri(Uri.fromFile(clip)).build()
                    ))
                    player.prepare()
                    player.play()
                    withTimeout(10_000L) { while (!player.isPlaying) delay(20L) }

                    RexyManualFade.toggle()
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.Out && it.gain < 0.75f }
                    }
                    assertTrue(player.playWhenReady)
                    assertTrue(player.volume < 0.75f)
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.FadedPause }
                    }
                    assertFalse(player.playWhenReady)
                    assertEquals(1f, player.volume, 0.001f)
                    assertEquals(0f, RexyManualFade.state.value.displayGain, 0f)

                    RexyManualFade.toggle()
                    assertEquals(0f, player.volume, 0.001f)
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.Idle }
                    }
                    assertTrue(player.playWhenReady)
                    assertEquals(1f, player.volume, 0.001f)

                    RexyPlaybackGain.setSleep(player, 0.5f)
                    RexyManualFade.toggle()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    assertTrue(player.volume < 0.375f)
                    assertTrue(RexyManualFade.interceptToggle())
                    withTimeout(4_000L) { RexyManualFade.state.first { it.phase == ManualFadePhase.Idle } }
                    assertTrue(player.playWhenReady)
                    assertEquals(0.5f, player.volume, 0.001f)
                    RexyPlaybackGain.setSleep(player, 1f)

                    RexyManualFade.toggle()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    player.seekToNextMediaItem()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.phase == ManualFadePhase.Idle } }
                    assertEquals(1f, player.volume, 0.001f)
                    assertTrue(player.playWhenReady)

                    RexyManualFade.toggle()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    RexyManualFade.onVolumeAdjustment()
                    assertEquals(1f, RexyManualFade.state.value.displayGain, 0f)
                    withTimeout(4_000L) { RexyManualFade.state.first { it.phase == ManualFadePhase.Idle } }
                    assertTrue(player.playWhenReady)
                    assertEquals(1f, player.volume, 0.001f)
                    assertEquals(deviceVolume, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                } finally {
                    RexyManualFade.detach(player)
                    RexyPlaybackGain.detach(player)
                    player.release()
                }
            }
        } finally {
            clip.delete()
        }
    }
}
