package com.rex.rexy.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "listening_summary_cache", primaryKeys = ["songKey"])
internal data class ListeningSummaryCache(@Embedded val summary: SongListeningSummary)

@Entity(tableName = "listening_summary_boundary")
internal data class ListeningSummaryBoundary(@PrimaryKey val id: Int, val beforeMs: Long)

@Entity(tableName = "dirty_listening_summary")
internal data class DirtyListeningSummary(@PrimaryKey val songKey: String)

private const val DAY_MS = 86_400_000L
private val summedColumns = listOf("recordedSessionCount", "meaningfulPlayCount", "totalListenedMs", "sampleCount",
    "partialCount", "manualSelectionCount", "manualReplayCount", "manualSkipCount", "naturalCompletionCount")
private val maximumColumns = listOf("lastExposureAtMs", "lastMeaningfulListenAtMs", "lastMeaningfulStartedAtMs",
    "lastRecommendationExposureStartedAtMs", "maxSessionCoverageMs")
private val columns = (listOf("songKey") + summedColumns + maximumColumns).joinToString()
private val combinedColumns = (summedColumns.map { "SUM($it) AS $it" } + maximumColumns.map { "MAX($it) AS $it" })
    .joinToString()

/** Read inside the same transaction as the recommendation activity query. Raw events stay authoritative. */
internal fun RexyDatabase.readCachedListeningSummaries(nowMs: Long): List<SongListeningSummary> {
    val sql = openHelper.writableDatabase
    val boundary = nowMs - Math.floorMod(nowMs, DAY_MS)
    val previous = sql.query("SELECT beforeMs FROM listening_summary_boundary WHERE id = 1").use {
        if (it.moveToFirst()) it.getLong(0) else null
    }
    if (previous == null) sql.installSummaryInvalidation()
    if (previous == null || previous > boundary) {
        // A clock correction can move cached dates back into the future.
        sql.execSQL("DELETE FROM listening_summary_cache")
        sql.execSQL("DELETE FROM dirty_listening_summary")
        sql.rebuildSummary(boundary, "")
    } else {
        val needsRepair = sql.query("SELECT 1 FROM dirty_listening_summary LIMIT 1").use { it.moveToFirst() }
        if (needsRepair) {
            val dirty = "songKey IN (SELECT songKey FROM dirty_listening_summary)"
            sql.execSQL("DELETE FROM listening_summary_cache WHERE $dirty")
            sql.rebuildSummary(previous, "AND $dirty")
            sql.execSQL("DELETE FROM dirty_listening_summary")
        }
        if (previous < boundary) {
            sql.execSQL("""
                CREATE TEMP TABLE rexy_summary_delta AS $LISTENING_SUMMARIES_PROJECTION
                WHERE startedAtMs >= ? AND startedAtMs < ? AND ${ListeningRules.RECORDED_SQL} GROUP BY songKey
            """.trimIndent(), arrayOf(previous, boundary))
            try {
                sql.execSQL("""
                    INSERT OR REPLACE INTO listening_summary_cache ($columns)
                    SELECT $columns FROM (
                        SELECT songKey, $combinedColumns FROM (
                            SELECT $columns FROM rexy_summary_delta
                            UNION ALL
                            SELECT $columns FROM listening_summary_cache
                            WHERE songKey IN (SELECT songKey FROM rexy_summary_delta)
                        ) GROUP BY songKey
                    )
                """.trimIndent())
            } finally {
                sql.execSQL("DROP TABLE rexy_summary_delta")
            }
        }
    }
    if (previous != boundary) {
        sql.execSQL("INSERT OR REPLACE INTO listening_summary_boundary (id, beforeMs) VALUES (1, ?)", arrayOf(boundary))
    }
    return playEvents().readListeningSummarySnapshot(SimpleSQLiteQuery("""
        SELECT songKey, $combinedColumns FROM (
            SELECT $columns FROM listening_summary_cache
            UNION ALL
            SELECT $columns FROM ($LISTENING_SUMMARIES_PROJECTION
                WHERE startedAtMs >= ? AND startedAtMs <= ? AND ${ListeningRules.RECORDED_SQL} GROUP BY songKey)
        ) GROUP BY songKey ORDER BY songKey
    """.trimIndent(), arrayOf(boundary, nowMs - Math.floorMod(nowMs, 1000L) + 999)))
}

private fun SupportSQLiteDatabase.rebuildSummary(beforeMs: Long, filter: String) {
    execSQL("""
        INSERT INTO listening_summary_cache ($columns)
        SELECT $columns FROM ($LISTENING_SUMMARIES_PROJECTION
            WHERE startedAtMs < ? AND ${ListeningRules.RECORDED_SQL} $filter GROUP BY songKey)
    """.trimIndent(), arrayOf(beforeMs))
}

private fun SupportSQLiteDatabase.installSummaryInvalidation() {
    for ((operation, row) in listOf("INSERT" to "NEW", "DELETE" to "OLD", "UPDATE" to "OLD", "UPDATE" to "NEW")) {
        execSQL("""
            CREATE TRIGGER IF NOT EXISTS rexy_summary_${operation}_$row AFTER $operation ON play_events
            WHEN $row.startedAtMs < (SELECT beforeMs FROM listening_summary_boundary WHERE id = 1)
            BEGIN
                INSERT INTO dirty_listening_summary SELECT $row.songKey
                WHERE NOT EXISTS (SELECT 1 FROM dirty_listening_summary WHERE songKey = $row.songKey);
            END
        """.trimIndent())
    }
}
