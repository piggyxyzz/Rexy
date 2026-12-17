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
                        MediaItem.Builder().setMediaId("two").setUri(Uri.fromFile(clip)).build(),
                        MediaItem.Builder().setMediaId("three").setUri(Uri.fromFile(clip)).build()
                    ))
                    player.prepare()
                    player.play()
                    withTimeout(10_000L) { while (!player.isPlaying) delay(20L) }

                    val first = requireNotNull(RexyManualFade.startHold())
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.Out && it.gain < 0.75f }
                    }
                    assertTrue(player.playWhenReady)
                    assertTrue(player.volume < 0.75f)
                    RexyManualFade.releaseHold(first)
                    val reduced = RexyManualFade.state.value
                    assertEquals(ManualFadePhase.PartialOut, reduced.phase)
                    assertEquals(reduced.gain, player.volume, 0.001f)
                    delay(2_200L)
                    assertEquals(reduced, RexyManualFade.state.value)
                    assertEquals(reduced.gain, player.volume, 0.001f)
                    assertTrue(player.playWhenReady)

                    // Natural advances keep the reduced level, unlike deliberate skips.
                    player.seekTo(player.duration - 250L)
                    withTimeout(5_000L) {
                        while (player.currentMediaItemIndex != 1) delay(20L)
                    }
                    assertEquals(reduced, RexyManualFade.state.value)
                    assertEquals(reduced.gain, player.volume, 0.001f)

                    // Reverse from the retained level. A stale release must not stop this hold.
                    val reverse = requireNotNull(RexyManualFade.startHold())
                    assertEquals(ManualFadePhase.In, RexyManualFade.state.value.phase)
                    assertEquals(reduced.gain, player.volume, 0.001f)
                    RexyManualFade.releaseHold(first)
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.Idle }
                    }
                    RexyManualFade.releaseHold(reverse)
                    assertTrue(player.playWhenReady)
                    assertEquals(1f, player.volume, 0.001f)

                    val fullOut = requireNotNull(RexyManualFade.startHold())
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.FadedPause }
                    }
                    RexyManualFade.releaseHold(fullOut)
                    assertFalse(player.playWhenReady)
                    assertEquals(1f, player.volume, 0.001f)
                    assertEquals(0f, RexyManualFade.state.value.displayGain, 0f)

                    val fadeIn = requireNotNull(RexyManualFade.startHold())
                    assertEquals(0f, player.volume, 0.001f)
                    withTimeout(4_000L) {
                        RexyManualFade.state.first { it.phase == ManualFadePhase.In && it.gain > 0.25f }
                    }
                    RexyManualFade.releaseHold(fadeIn)
                    val partialIn = RexyManualFade.state.value
                    assertEquals(ManualFadePhase.PartialIn, partialIn.phase)
                    delay(2_200L)
                    assertEquals(partialIn, RexyManualFade.state.value)
                    assertEquals(partialIn.gain, player.volume, 0.001f)
                    assertTrue(player.playWhenReady)

                    // A normal tap still pauses after a released partial fade.
                    assertFalse(RexyManualFade.interceptToggle())
                    player.pause()
                    assertEquals(1f, player.volume, 0.001f)
                    player.play()
                    assertEquals(1f, player.volume, 0.001f)
                    withTimeout(10_000L) { while (!player.isPlaying) delay(20L) }

                    RexyPlaybackGain.setSleep(player, 0.5f)
                    RexyManualFade.toggle()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    assertTrue(player.volume < 0.375f)
                    assertTrue(RexyManualFade.interceptToggle())
                    withTimeout(4_000L) { RexyManualFade.state.first { it.phase == ManualFadePhase.Idle } }
                    assertTrue(player.playWhenReady)
                    assertEquals(0.5f, player.volume, 0.001f)
                    RexyPlaybackGain.setSleep(player, 1f)

                    val skippedHold = requireNotNull(RexyManualFade.startHold())
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    player.seekToNextMediaItem()
                    withTimeout(4_000L) { RexyManualFade.state.first { it.phase == ManualFadePhase.Idle } }
                    RexyManualFade.releaseHold(skippedHold)
                    assertEquals(1f, player.volume, 0.001f)
                    assertTrue(player.playWhenReady)

                    val sliderHold = requireNotNull(RexyManualFade.startHold())
                    withTimeout(4_000L) { RexyManualFade.state.first { it.gain < 0.75f } }
                    RexyManualFade.releaseHold(sliderHold)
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
