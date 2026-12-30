package com.rex.rexy.playback

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.rex.rexy.data.local.ListeningCheckpoint
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.PlayEventStore
import com.rex.rexy.data.local.SongKey

private const val LISTENING_SONG_KEY = "rexy.listening.songKey"
internal const val LISTENING_DURATION_MS = "rexy.listening.durationMs"
private const val LISTENING_START = "rexy.listening.start"
private const val CHECKPOINT_INTERVAL_MS = 2_000L

internal fun Bundle.putListeningSong(song: ListeningSong) {
    putString(LISTENING_SONG_KEY, song.songKey)
    putLong(LISTENING_DURATION_MS, song.durationMs)
}

internal fun Bundle.putListeningStart(start: ListeningStart) {
    putString(LISTENING_START, start.name)
}

/** Media3 reports both an indexed selection and a skip as a seek transition. */
@OptIn(UnstableApi::class)
internal class ListeningCommandPlayer(
    player: Player,
    private val tracker: PlayEventTracker,
    private val onTransport: () -> Unit = {}
) : ForwardingPlayer(player) {
    // Even an idempotent pause supersedes a pending radio start without firing a player event.
    override fun play() {
        onTransport()
        super.play()
    }

    override fun pause() {
        onTransport()
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        onTransport()
        super.setPlayWhenReady(playWhenReady)
    }

    override fun seekTo(positionMs: Long) {
        onTransport()
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        onTransport()
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) =
        QueueStartupProfile.measure("service_apply_timeline", mediaItems.size) {
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
        }

    override fun setRepeatMode(repeatMode: Int) {
        if (currentMediaItem?.isMemorySegment != true) {
            onTransport()
            super.setRepeatMode(repeatMode)
        }
    }

    override fun setShuffleModeEnabled(enabled: Boolean) {
        if (currentMediaItem?.isMemorySegment != true) {
            onTransport()
            super.setShuffleModeEnabled(enabled)
        }
    }

    private fun transport(reason: ListeningEnd, action: () -> Unit) {
        onTransport()
        tracker.withCommand(reason, action)
    }

    override fun seekToNext() = transport(ListeningEnd.MANUAL_SKIP) { super.seekToNext() }
    override fun seekToNextMediaItem() = transport(ListeningEnd.MANUAL_SKIP) { super.seekToNextMediaItem() }
    override fun seekToPrevious() = transport(ListeningEnd.MANUAL_SKIP) { super.seekToPrevious() }
    override fun seekToPreviousMediaItem() = transport(ListeningEnd.MANUAL_SKIP) { super.seekToPreviousMediaItem() }
    override fun stop() = transport(ListeningEnd.STOPPED) { super.stop() }
}

internal class PlayEventTracker(
    private val player: Player,
    private val accumulator: ListenAccumulator,
    private val record: (ListeningCheckpoint) -> Unit,
    private val handler: Handler = Handler(player.applicationLooper)
) : Player.Listener {

    constructor(context: Context, player: Player) : this(
        player,
        ListenAccumulator(SystemClock::elapsedRealtime, System::currentTimeMillis),
        { PlayEventStore.record(context.applicationContext, it) }
    )

    private var speed = 1f
    private var command: ListeningEnd? = null
    private var seeking = false
    private var endedSongKey: String? = null
    private val checkpoint = object : Runnable {
        override fun run() {
            if (!player.isPlaying) return
            samplePosition()
            saveCheckpoint()
            handler.postDelayed(this, CHECKPOINT_INTERVAL_MS)
        }
    }

    fun withCommand(reason: ListeningEnd, action: () -> Unit) {
        val previous = command
        command = reason
        try {
            action()
        } finally {
            command = previous
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        // Media3 delivers the old position before an item transition, while the player already exposes the new one.
        accumulator.observePosition(oldPosition.contentPositionMs, speed)
        accumulator.resetPosition(newPosition.contentPositionMs.takeIf { it >= 0 })
        seeking = reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val next = mediaItem?.listeningSong()
        val start = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> ListeningStart.AUTOMATIC_QUEUE
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> ListeningStart.AUTOMATIC_REPEAT
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ->
                if (command == ListeningEnd.MANUAL_SKIP) ListeningStart.MANUAL_SKIP else ListeningStart.MANUAL_SELECTION
            else -> mediaItem?.mediaMetadata?.extras?.getString(LISTENING_START)?.let { tag ->
                ListeningStart.entries.firstOrNull { it.name == tag }
            }
        }
        val reachedEnd = start == ListeningStart.AUTOMATIC_QUEUE || start == ListeningStart.AUTOMATIC_REPEAT
        val end = when {
            reachedEnd -> ListeningEnd.NATURAL_END
            start == ListeningStart.MANUAL_SKIP -> ListeningEnd.MANUAL_SKIP
            start == ListeningStart.MANUAL_SELECTION -> ListeningEnd.MANUAL_SELECTION
            else -> ListeningEnd.QUEUE_CHANGE
        }
        val origin = if (start == ListeningStart.MANUAL_SELECTION && next?.songKey != null &&
            next.songKey == endedSongKey) ListeningStart.MANUAL_REPLAY else start
        endedSongKey = null
        seeking = false
        accumulator.switchTo(next, player.isPlaying, reachedEnd, origin, end, player.contentPosition)?.let(record)
        saveCheckpoint()
        scheduleCheckpoint()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && !accumulator.hasTarget) {
            val song = player.currentMediaItem?.listeningSong()
            val replay = song?.songKey != null && song.songKey == endedSongKey &&
                (song.durationMs <= 0 || player.contentPosition < song.durationMs)
            accumulator.switchTo(song, true, false, ListeningStart.MANUAL_REPLAY.takeIf { replay },
                positionMs = player.contentPosition)
            endedSongKey = null
            saveCheckpoint()
        } else {
            if (!isPlaying) samplePosition()
            if (accumulator.setPlaying(isPlaying, player.contentPosition)) saveCheckpoint()
        }
        if (isPlaying) seeking = false
        scheduleCheckpoint()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player.isPlaying) seeking = false
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        samplePosition()
        speed = playbackParameters.speed
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> if (!seeking) interruption()
            Player.STATE_ENDED -> finish(ListeningEnd.NATURAL_END)
            Player.STATE_IDLE -> finish(command ?: ListeningEnd.INTERRUPTED)
        }
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) interruption()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) return
        when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> finish(ListeningEnd.NATURAL_END)
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> interruption()
        }
    }

    override fun onPlayerError(error: PlaybackException) = finish(ListeningEnd.INTERRUPTED)

    fun flush() = finish(ListeningEnd.SHUTDOWN)

    private fun interruption() {
        if (accumulator.interrupt()) {
            samplePosition()
            saveCheckpoint()
        }
    }

    private fun finish(reason: ListeningEnd) {
        handler.removeCallbacks(checkpoint)
        samplePosition()
        val completed = reason == ListeningEnd.NATURAL_END
        accumulator.finish(completed, reason)?.let {
            endedSongKey = it.song.songKey.takeIf { completed }
            record(it)
        }
    }

    private fun samplePosition() {
        if (accumulator.isAdvancing) accumulator.observePosition(player.contentPosition, speed)
    }

    private fun saveCheckpoint() {
        accumulator.checkpoint()?.let(record)
    }

    private fun scheduleCheckpoint() {
        handler.removeCallbacks(checkpoint)
        if (player.isPlaying && accumulator.hasTarget) {
            handler.postDelayed(checkpoint, CHECKPOINT_INTERVAL_MS)
        }
    }

    private fun MediaItem.listeningSong(): ListeningSong? {
        if (isMemorySegment || mediaId.toLongOrNull() == null) return null
        val title = mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown title"
        val artist = mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown artist"
        val album = mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown album"
        val duration = mediaMetadata.extras?.getLong(LISTENING_DURATION_MS)?.coerceAtLeast(0) ?: 0
        val key = mediaMetadata.extras?.getString(LISTENING_SONG_KEY)
            ?: SongKey.of(title, artist, album, duration)
        return ListeningSong(key, title, artist, album, duration)
    }
}
