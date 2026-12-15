package com.rex.rexy.data.backup

import android.util.JsonWriter
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.PlayEventDao

/** The caller holds a database snapshot for the entire traversal. */
internal fun PlayEventDao.forEachBackupEvent(consume: (PlayEvent) -> Unit): Int {
    var started = Long.MIN_VALUE
    var id = Long.MIN_VALUE
    var count = 0
    while (true) {
        val sameTimestamp = backupPageAt(started, id, 512)
        val page = if (sameTimestamp.size == 512) sameTimestamp
        else sameTimestamp + backupPageAfter(started, 512 - sameTimestamp.size)
        if (page.isEmpty()) return count
        page.forEach(consume)
        count += page.size
        started = page.last().startedAtMs
        id = page.last().id
    }
}

internal fun JsonWriter.writeListeningEvent(event: PlayEvent) {
    beginObject()
    name("songKey").value(event.songKey)
    event.sessionId?.let { name("sessionId").value(it) }
    name("title").value(event.title)
    name("artist").value(event.artist)
    name("album").value(event.album)
    name("durationMs").value(event.durationMs)
    name("startedAtMs").value(event.startedAtMs)
    name("listenedMs").value(event.listenedMs)
    name("completed").value(event.completed)
    writeListeningBehavior(event.behavior)
    endObject()
}
