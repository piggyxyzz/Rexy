package com.rex.rexy.data.backup

import androidx.sqlite.db.SimpleSQLiteQuery
import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase

internal data class ListeningEventMerge(val added: Int, val existing: Int)

/** The caller owns the restore transaction. Re-reading the private stream keeps heap use bounded. */
internal fun mergeListeningEvents(
    db: RexyDatabase,
    hasLegacy: Boolean,
    readEvents: ((PlayEvent) -> Unit) -> Unit
): ListeningEventMerge {
    val dao = db.playEvents()
    val sqlite = db.openHelper.writableDatabase
    val originalLastId = if (hasLegacy) dao.lastEventId() else 0L
    if (hasLegacy) {
        sqlite.execSQL("CREATE TEMP TABLE rexy_restore_consumed (id INTEGER PRIMARY KEY)")
        sqlite.execSQL("""
            CREATE TEMP TABLE rexy_restore_progress (
                songKey TEXT, startedAtMs INTEGER, title TEXT, artist TEXT, album TEXT,
                durationMs INTEGER, listenedMs INTEGER, completed INTEGER, lastId INTEGER NOT NULL,
                PRIMARY KEY (songKey, startedAtMs, title, artist, album, durationMs, listenedMs, completed)
            ) WITHOUT ROWID
        """.trimIndent())
    }
    var added = 0
    var existing = 0

    try {
        val hasLegacyLocal = dao.hasLegacySessions()
        val batch = ArrayList<PlayEvent>(512)
        fun mergeModernBatch() {
            if (batch.isEmpty()) return
            val sessions = dao.findSessions(batch.map { requireNotNull(it.sessionId) }).associateBy(PlayEvent::sessionId)
            val inserts = ArrayList<PlayEvent>()
            for (event in batch) {
                val match = sessions[event.sessionId] ?: if (hasLegacyLocal && event.behavior?.depth != ListeningDepth.SAMPLE) {
                    dao.findLegacySession(event.songKey, event.title, event.artist, event.album,
                        event.durationMs, event.startedAtMs, event.listenedMs, event.completed)
                } else null
                if (match == null) {
                    inserts += event
                    continue
                }
                val behavior = match.behavior ?: event.behavior?.takeIf { match.legacyTuple() == event.legacyTuple() }
                if (match.sessionId == null || behavior != match.behavior) {
                    dao.updateSession(match.copy(sessionId = event.sessionId, behavior = behavior))
                }
                if (hasLegacy) sqlite.execSQL("INSERT OR IGNORE INTO rexy_restore_consumed VALUES (?)", arrayOf(match.id))
                existing++
            }
            if (inserts.isNotEmpty()) {
                val written = dao.insertSessions(inserts).count { it != -1L }
                added += written
                existing += inserts.size - written
            }
            batch.clear()
        }

        readEvents { event ->
            if (event.sessionId != null) {
                batch += event
                if (batch.size == 512) mergeModernBatch()
            }
        }
        mergeModernBatch()
        if (hasLegacy) readEvents { event ->
            if (event.sessionId != null) return@readEvents
            val tuple = listOf<Any>(event.songKey, event.startedAtMs, event.title, event.artist,
                event.album, event.durationMs, event.listenedMs, event.completed)
            val lastId = dao.findRestoreMatch(SimpleSQLiteQuery("""
                SELECT lastId FROM rexy_restore_progress WHERE songKey = ? AND startedAtMs = ? AND title = ?
                  AND artist = ? AND album = ? AND durationMs = ? AND listenedMs = ? AND completed = ?
            """.trimIndent(), tuple.toTypedArray())) ?: 0L
            val match = dao.findRestoreMatch(SimpleSQLiteQuery("""
                SELECT p.id FROM play_events p
                WHERE p.songKey = ? AND p.startedAtMs = ? AND p.title = ? AND p.artist = ?
                  AND p.album = ? AND p.durationMs = ? AND p.listenedMs = ? AND p.completed = ?
                  AND p.id > ? AND p.id <= ? AND p.behavior_depth IS NOT 'SAMPLE'
                  AND NOT EXISTS (SELECT 1 FROM rexy_restore_consumed c WHERE c.id = p.id)
                ORDER BY p.id LIMIT 1
            """.trimIndent(), (tuple + listOf(lastId, originalLastId)).toTypedArray()))
            sqlite.execSQL("INSERT OR REPLACE INTO rexy_restore_progress VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                (tuple + (match ?: originalLastId)).toTypedArray())
            if (match == null) {
                dao.insert(event)
                added++
            } else {
                existing++
            }
        }
    } finally {
        if (hasLegacy) {
            sqlite.execSQL("DROP TABLE rexy_restore_progress")
            sqlite.execSQL("DROP TABLE rexy_restore_consumed")
        }
    }
    return ListeningEventMerge(added, existing)
}

private fun PlayEvent.legacyTuple(): PlayEvent = copy(id = 0L, sessionId = null, behavior = null)
