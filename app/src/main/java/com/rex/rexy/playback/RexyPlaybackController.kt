package com.rex.rexy.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.rex.rexy.data.local.LocalSong

class RexyPlaybackController(context: Context) {

    private val player = ExoPlayer.Builder(
        context.applicationContext
    ).build()

    private var currentSongId: Long? = null

    fun playOrPause(song: LocalSong) {
        if (currentSongId == song.id) {
            if (player.playWhenReady) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                }
                player.play()
            }
        } else {
            currentSongId = song.id

            player.setMediaItem(
                MediaItem.fromUri(song.uri)
            )

            player.prepare()
            player.play()
        }
    }

    fun release() {
        player.release()
    }
}