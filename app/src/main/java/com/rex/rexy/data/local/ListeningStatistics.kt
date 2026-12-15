package com.rex.rexy.data.local

/** Statistics use recorded elapsed time. Media positions and end reasons are independent signals. */
internal object ListeningRules {
    const val SAMPLE_LIMIT_MS = 5_000L
    const val FULL_LISTEN_MS = 30_000L

    // Keep the SQL and Kotlin predicates beside the same constants. The parity test exercises both.
    const val MEANINGFUL_SQL = "(listenedMs >= $SAMPLE_LIMIT_MS AND " +
        "(listenedMs >= $FULL_LISTEN_MS OR (durationMs > 0 AND 2 * listenedMs >= durationMs)))"
    const val RECORDED_SQL = "listenedMs > 0 AND startedAtMs > 0"
    const val NOT_FUTURE_SQL = "startedAtMs <= CAST(strftime('%s', 'now') AS INTEGER) * 1000 + 999"
    const val NATURAL_COMPLETION_SQL = "(behavior_endReason = 'NATURAL_END' OR (behavior_endReason IS NULL AND completed = 1))"

    // Recommendations retain the historical exposure window and exclude Phase 2 sample-only rows from it.
    const val RECOMMENDATION_EXPOSURE_SQL = "behavior_depth IS NOT 'SAMPLE'"

    fun depth(listenedMs: Long, durationMs: Long): ListeningDepth = when {
        listenedMs < SAMPLE_LIMIT_MS -> ListeningDepth.SAMPLE
        listenedMs >= FULL_LISTEN_MS || (durationMs > 0 && 2 * listenedMs >= durationMs) -> ListeningDepth.SUBSTANTIAL
        else -> ListeningDepth.PARTIAL
    }

    fun shouldPersist(listenedMs: Long, startedAtMs: Long, behavior: ListeningBehavior?): Boolean =
        listenedMs > 0 && startedAtMs > 0 && (listenedMs >= SAMPLE_LIMIT_MS || behavior?.depth == ListeningDepth.SAMPLE)
}

internal val PlayEvent.isMeaningful: Boolean
    get() = startedAtMs > 0 && ListeningRules.depth(listenedMs, durationMs) == ListeningDepth.SUBSTANTIAL

internal val PlayEvent.reachedNaturalEnd: Boolean?
    get() = behavior?.endReason?.let { it == ListeningEnd.NATURAL_END } ?: true.takeIf { completed }

enum class TrackExposure { UNHEARD, SAMPLED_ONLY, HEARD }

/** Aggregated per song. Exposure falls back to the known session start when no later timestamp was recorded. */
data class SongListeningSummary(
    val songKey: String,
    val recordedSessionCount: Int,
    val meaningfulPlayCount: Int,
    val totalListenedMs: Long,
    val sampleCount: Int,
    val partialCount: Int,
    val lastExposureAtMs: Long,
    /** A measured meaningful-listening timestamp remains unknown for older events without the signal. */
    val lastMeaningfulListenAtMs: Long?,
    val lastMeaningfulStartedAtMs: Long?,
    val lastRecommendationExposureStartedAtMs: Long?,
    /** Best measured single-session coverage. The log does not contain cross-session spans. */
    val maxSessionCoverageMs: Long?,
    val manualSelectionCount: Int?,
    val manualReplayCount: Int?,
    val manualSkipCount: Int?,
    val naturalCompletionCount: Int?
)

internal val SongListeningSummary?.exposure: TrackExposure
    get() = when {
        this == null -> TrackExposure.UNHEARD
        sampleCount == recordedSessionCount -> TrackExposure.SAMPLED_ONLY
        else -> TrackExposure.HEARD
    }

/** Projection for Discover's bounded activity query. The full events remain the source of truth. */
data class DiscoverListeningEvent(
    val songKey: String,
    val startedAtMs: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val uniqueHeardMs: Long?,
    val startReason: ListeningStart?,
    val endReason: ListeningEnd?,
    val listenedAtMs: Long,
    val meaningful: Boolean,
    val naturalEnd: Boolean
)
