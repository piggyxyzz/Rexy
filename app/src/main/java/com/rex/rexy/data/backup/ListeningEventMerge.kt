package com.rex.rexy.data.backup

import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.PlayEventDao
import com.rex.rexy.data.local.ListeningDepth

internal data class ListeningEventMerge(val added: Int, val existing: Int)

/** Runs inside the restore transaction. Legacy tuples preserve multiplicity. */
internal fun mergeListeningEvents(dao: PlayEventDao, incoming: List<PlayEvent>): ListeningEventMerge {
    if (incoming.isEmpty()) return ListeningEventMerge(0, 0)
    val current = dao.readAllForBackup()
    val sessions = current.mapNotNull { event -> event.sessionId?.let { it to event } }.toMap()
    val legacy = current.filter { it.sessionId == null }.groupBy(PlayEvent::legacyTuple)
        .mapValues { (_, matches) -> ArrayDeque(matches) }
    val consumed = HashSet<Long>()
    var added = 0
    var existing = 0

    // Reserve ID matches before the legacy pass so one local row cannot absorb two incoming rows.
    for (event in incoming) {
        val sessionId = event.sessionId ?: continue
        val match = sessions[sessionId] ?: if (event.behavior?.depth != ListeningDepth.SAMPLE) {
            legacy[event.legacyTuple()]?.removeFirstOrNull()
        } else null
        if (match != null) {
            val behavior = match.behavior ?: event.behavior?.takeIf { match.legacyTuple() == event.legacyTuple() }
            if (match.sessionId == null || behavior != match.behavior) {
                dao.updateSession(match.copy(sessionId = sessionId, behavior = behavior))
            }
            consumed.add(match.id)
            existing++
        } else if (dao.insertSession(event) != -1L) {
            added++
        } else {
            existing++
        }
    }

    val remaining = current.filter { it.id !in consumed && it.behavior?.depth != ListeningDepth.SAMPLE }
        .groupingBy(PlayEvent::legacyTuple)
        .eachCount().toMutableMap()
    for (event in incoming) {
        if (event.sessionId != null) continue
        val tuple = event.legacyTuple()
        val count = remaining[tuple] ?: 0
        if (count == 0) {
            dao.insert(event)
            added++
        } else {
            remaining[tuple] = count - 1
            existing++
        }
    }
    return ListeningEventMerge(added, existing)
}

private fun PlayEvent.legacyTuple(): PlayEvent = copy(id = 0L, sessionId = null, behavior = null)
