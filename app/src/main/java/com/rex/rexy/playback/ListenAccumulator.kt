package com.rex.rexy.playback

import com.rex.rexy.data.local.PlayEventDraft

internal data class ListenTarget(
    val mediaId: Long,
    val title: String,
    val artist: String
)

/**
 * Counts how long a track was really played, independent of seeking.
 *
 * Time is measured with a monotonic clock while the player is playing, so
 * pauses, seeks and backgrounding don't distort it. Pure logic with
 * injected clocks, so it can be unit tested without a player.
 *
 * Main-thread confined, like the player that feeds it.
 */
internal class ListenAccumulator(
    private val elapsedClock: () -> Long,
    private val wallClock: () -> Long
) {
    companion object {
        /** Shorter listens are noise from skipping through a queue. */
        const val MIN_RECORD_MS = 5_000L
    }

    private var target: ListenTarget? = null
    private var accumulatedMs = 0L
    private var playingSince: Long? = null
    private var startedAtMs = 0L

    val hasTarget: Boolean get() = target != null

    /**
     * Finish the current track and start tracking [next] (may be null).
     * Returns the finished listen, or null if it was too short to keep.
     */
    fun switchTo(
        next: ListenTarget?,
        isPlaying: Boolean,
        previousCompleted: Boolean
    ): PlayEventDraft? {
        val finished = finish(previousCompleted)
        target = next
        if (next != null && isPlaying) setPlaying(true)
        return finished
    }

    fun setPlaying(playing: Boolean) {
        if (target == null) return
        val now = elapsedClock()

        if (playing) {
            if (playingSince == null) {
                playingSince = now
                if (startedAtMs == 0L) startedAtMs = wallClock()
            }
        } else {
            playingSince?.let {
                accumulatedMs += (now - it).coerceAtLeast(0L)
            }
            playingSince = null
        }
    }

    /**
     * End the current listen. [completed] means playback reached the track's
     * natural end, not merely that most of it was heard.
     */
    fun finish(completed: Boolean): PlayEventDraft? {
        val current = target ?: return null
        setPlaying(false)

        val listened = accumulatedMs
        val started = startedAtMs

        target = null
        accumulatedMs = 0L
        startedAtMs = 0L
        playingSince = null

        if (listened < MIN_RECORD_MS) return null

        return PlayEventDraft(
            mediaId = current.mediaId,
            fallbackTitle = current.title,
            fallbackArtist = current.artist,
            startedAtMs = started,
            listenedMs = listened,
            completed = completed
        )
    }
}
