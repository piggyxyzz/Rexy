package com.rex.rexy.playback

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.rex.rexy.data.local.PlayEventDraft
import com.rex.rexy.data.local.PlayEventStore

/**
 * Feeds player events into a [ListenAccumulator] and logs finished listens.
 * Attach to the player, and call [flush] before the player is released.
 */
class PlayEventTracker(
    context: Context,
    private val player: Player
) : Player.Listener {

    private val appContext = context.applicationContext

    private val accumulator = ListenAccumulator(
        elapsedClock = SystemClock::elapsedRealtime,
        wallClock = System::currentTimeMillis
    )

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int
    ) {
        // AUTO and REPEAT mean the previous track played to its end.
        val finishedNaturally =
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT

        emit(
            accumulator.switchTo(
                next = targetOf(mediaItem),
                isPlaying = player.isPlaying,
                previousCompleted = finishedNaturally
            )
        )
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && !accumulator.hasTarget) {
            // First play, or replaying after the queue ended.
            emit(
                accumulator.switchTo(
                    next = targetOf(player.currentMediaItem),
                    isPlaying = true,
                    previousCompleted = false
                )
            )
        } else {
            accumulator.setPlaying(isPlaying)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) {
            emit(accumulator.finish(completed = true))
        }
    }

    /** Persist the in-progress listen, e.g. when the service shuts down. */
    fun flush() {
        emit(accumulator.finish(completed = false))
    }

    private fun emit(draft: PlayEventDraft?) {
        if (draft != null) PlayEventStore.record(appContext, draft)
    }

    private fun targetOf(item: MediaItem?): ListenTarget? {
        if (item == null) return null
        val id = item.mediaId.toLongOrNull() ?: return null

        return ListenTarget(
            mediaId = id,
            title = item.mediaMetadata.title?.toString()
                ?.takeIf { it.isNotBlank() } ?: "Unknown title",
            artist = item.mediaMetadata.artist?.toString()
                ?.takeIf { it.isNotBlank() } ?: "Unknown artist"
        )
    }
}
