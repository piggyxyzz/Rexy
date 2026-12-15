package com.rex.rexy.data.local

enum class ListeningDepth { SAMPLE, PARTIAL, SUBSTANTIAL }

enum class ListeningStart {
    MANUAL_SELECTION, MANUAL_REPLAY, MANUAL_SKIP, QUEUE_START, AUTOMATIC_QUEUE, AUTOMATIC_REPEAT, RESUMED
}

enum class ListeningEnd {
    MANUAL_SELECTION, MANUAL_SKIP, QUEUE_CHANGE, NATURAL_END, STOPPED, INTERRUPTED, SHUTDOWN
}

/** Nullable fields allow older records to keep only the information they actually contain. */
data class ListeningBehavior(
    val depth: ListeningDepth? = null,
    val uniqueHeardMs: Long? = null,
    val lastPositionMs: Long? = null,
    val startReason: ListeningStart? = null,
    val endReason: ListeningEnd? = null,
    val interruptionCount: Int? = null,
    val lastMeaningfulAtMs: Long? = null
)

