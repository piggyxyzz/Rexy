package com.rex.rexy.playback

import com.rex.rexy.data.local.ListeningBehavior
import com.rex.rexy.data.local.ListeningCheckpoint
import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.ListeningRules
import java.util.UUID

/** Main-thread confined. Elapsed listening time and observed content spans are independent. */
internal class ListenAccumulator(
    private val elapsedClock: () -> Long,
    private val wallClock: () -> Long,
    private val newSessionId: () -> String = { UUID.randomUUID().toString() }
) {
    companion object {
        const val MIN_RECORD_MS = ListeningRules.SAMPLE_LIMIT_MS
        private const val POSITION_TOLERANCE_MS = 100L
    }

    private data class Position(val mediaMs: Long, val elapsedMs: Long)

    private var target: ListeningSong? = null
    private var startReason: ListeningStart? = null
    private var session: ListeningCheckpoint? = null
    private var playingSince: Long? = null
    private val heard = HeardContent()
    private var position: Position? = null
    private var lastPositionMs: Long? = null
    private var interruptionCount = 0
    private var interruptionOpen = false
    private var lastMeaningfulAtMs: Long? = null
    private var meaningfulListenedMs = 0L

    val hasTarget: Boolean get() = target != null
    val isAdvancing: Boolean get() = playingSince != null

    fun switchTo(
        next: ListeningSong?,
        isPlaying: Boolean,
        previousCompleted: Boolean,
        start: ListeningStart? = null,
        previousEnd: ListeningEnd? = null,
        positionMs: Long? = null
    ): ListeningCheckpoint? {
        val finished = finish(previousCompleted, previousEnd)
        target = next
        startReason = start
        if (isPlaying) setPlaying(true, positionMs)
        return finished
    }

    /** Returns whether playback began, resumed, or stopped advancing. */
    fun setPlaying(playing: Boolean, positionMs: Long? = null): Boolean {
        val song = target ?: return false
        if (isAdvancing == playing) return false
        if (playing) {
            playingSince = elapsedClock()
            interruptionOpen = false
            resetPosition(positionMs)
            if (session == null) session = ListeningCheckpoint(newSessionId(), song, wallClock(), 0)
        } else {
            session = checkpoint()
            playingSince = null
            position = null
        }
        return true
    }

    fun interrupt(): Boolean {
        if (!isAdvancing || interruptionOpen) return false
        interruptionOpen = true
        interruptionCount++
        return true
    }

    fun resetPosition(positionMs: Long?) {
        position = if (isAdvancing) positionMs?.let { Position(it, elapsedClock()) } else null
    }

    fun observePosition(positionMs: Long, speed: Float) {
        if (!isAdvancing || positionMs < 0) return
        val now = elapsedClock()
        val end = target?.durationMs?.takeIf { it > 0 }?.let { positionMs.coerceAtMost(it) } ?: positionMs
        val anchor = position
        position = Position(end, now)
        if (anchor == null || end <= anchor.mediaMs) return
        val budget = (now - anchor.elapsedMs).coerceAtLeast(0) * speed.toDouble() + POSITION_TOLERANCE_MS
        if (end - anchor.mediaMs > budget) return
        heard.add(anchor.mediaMs, end)
        lastPositionMs = end
    }

    fun checkpoint(): ListeningCheckpoint? {
        val current = session ?: return null
        val elapsed = playingSince?.let { (elapsedClock() - it).coerceAtLeast(0) } ?: 0
        val listened = current.listenedMs + elapsed
        val depth = ListeningRules.depth(listened, current.song.durationMs)
        if (depth == ListeningDepth.SUBSTANTIAL && listened > meaningfulListenedMs) {
            lastMeaningfulAtMs = maxOf(current.startedAtMs, lastMeaningfulAtMs ?: 0, wallClock())
            meaningfulListenedMs = listened
        }
        return current.copy(
            listenedMs = listened,
            behavior = ListeningBehavior(
                depth = depth,
                uniqueHeardMs = heard.uniqueMs.takeIf { lastPositionMs != null },
                lastPositionMs = lastPositionMs,
                startReason = startReason,
                interruptionCount = interruptionCount,
                lastMeaningfulAtMs = lastMeaningfulAtMs
            )
        )
    }

    fun finish(completed: Boolean, end: ListeningEnd? = null): ListeningCheckpoint? {
        val current = checkpoint()
        val final = current?.copy(completed = completed, behavior = current.behavior?.copy(endReason = end))
        target = null
        startReason = null
        session = null
        playingSince = null
        position = null
        heard.clear()
        lastPositionMs = null
        interruptionCount = 0
        interruptionOpen = false
        lastMeaningfulAtMs = null
        meaningfulListenedMs = 0L
        return final
    }
}
