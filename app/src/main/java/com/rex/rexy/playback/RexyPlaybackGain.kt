package com.rex.rexy.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** Independent temporary gains. Neither writes Android's media volume. */
internal fun combinedPlaybackGain(manual: Float, sleep: Float): Float =
    manual.coerceIn(0f, 1f) * sleep.coerceIn(0f, 1f)

@androidx.annotation.OptIn(UnstableApi::class)
internal object RexyPlaybackGain {
    private var player: ExoPlayer? = null
    private var manual = 1f
    private var sleep = 1f

    fun attach(player: ExoPlayer) {
        this.player = player
        manual = 1f
        sleep = 1f
        apply(player)
    }

    fun detach(player: ExoPlayer) {
        if (this.player !== player) return
        this.player = null
        manual = 1f
        sleep = 1f
    }

    fun setManual(player: ExoPlayer, gain: Float) {
        if (this.player !== player) return
        manual = gain
        apply(player)
    }

    fun setSleep(player: ExoPlayer, gain: Float) {
        if (this.player !== player) return
        sleep = gain
        apply(player)
    }

    private fun apply(player: ExoPlayer) {
        val gain = combinedPlaybackGain(manual, sleep)
        if (player.volume != gain) player.volume = gain
    }
}
