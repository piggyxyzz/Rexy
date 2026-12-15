package com.rex.rexy.data.local

import android.content.Context
import android.util.Log
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ListeningSong(
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
) {
    constructor(song: LocalSong) : this(song.stableKey, song.title, song.artist, song.album, song.durationMs)
}

@Entity(tableName = "listening_checkpoints")
internal data class ListeningCheckpoint(
    @PrimaryKey val sessionId: String,
    @Embedded val song: ListeningSong,
    val startedAtMs: Long,
    val listenedMs: Long,
    /** Null while the session is active, including while paused. */
    val completed: Boolean? = null,
    @Embedded(prefix = "behavior_") val behavior: ListeningBehavior? = null
)

@Dao
internal interface ListeningCheckpointDao {
    @Query("SELECT * FROM listening_checkpoints ORDER BY startedAtMs, sessionId")
    fun all(): List<ListeningCheckpoint>

    @Upsert
    fun put(checkpoint: ListeningCheckpoint)

    @Query("DELETE FROM listening_checkpoints WHERE sessionId = :sessionId")
    fun remove(sessionId: String)
}

internal class ListeningSessionJournal(private val db: RexyDatabase) {
    private val checkpoints = db.listeningCheckpoints()
    private val events = db.playEvents()

    fun write(checkpoint: ListeningCheckpoint) {
        db.runInTransaction {
            if (!events.containsSession(checkpoint.sessionId)) checkpoints.put(checkpoint)
        }
        // Keep the terminal snapshot recoverable if promotion fails after the checkpoint commits.
        if (checkpoint.completed != null) db.runInTransaction { finalize(checkpoint) }
    }

    fun recover() {
        db.runInTransaction {
            for (checkpoint in checkpoints.all()) finalize(checkpoint)
        }
    }

    private fun finalize(checkpoint: ListeningCheckpoint) {
        val (sessionId, song, startedAtMs, listenedMs, completed, behavior) = checkpoint
        if (ListeningRules.shouldPersist(listenedMs, startedAtMs, behavior)) {
            events.insertSession(PlayEvent(
                songKey = song.songKey,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
                startedAtMs = startedAtMs,
                listenedMs = listenedMs,
                completed = completed ?: false,
                sessionId = sessionId,
                behavior = if (completed == null) behavior?.copy(endReason = ListeningEnd.INTERRUPTED) else behavior
            ))
        }
        checkpoints.remove(sessionId)
    }
}

/** Serializes recovery, checkpoint writes, and export snapshots across service instances. */
internal object PlayEventStore {
    private const val TAG = "RexyPlayEvents"
    private const val RETRY_MS = 2_000L
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val pending = PendingListeningWrites()
    private var recovered = false
    private var retryScheduled = false

    fun recover(context: Context) {
        val app = context.applicationContext
        worker.execute { drainOrRetry(app) }
    }

    fun record(context: Context, checkpoint: ListeningCheckpoint) {
        val app = context.applicationContext
        worker.execute {
            pending.add(checkpoint)
            if (!retryScheduled) drainOrRetry(app)
        }
    }

    suspend fun <T> snapshot(context: Context, read: (RexyDatabase) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val app = context.applicationContext
            worker.execute {
                if (!continuation.isActive) return@execute
                val db = try {
                    drain(app)
                } catch (error: Exception) {
                    scheduleRetry(app)
                    continuation.resumeWithException(error)
                    return@execute
                }
                try {
                    continuation.resume(db.runInTransaction(Callable { read(db) }))
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        }

    private fun drain(app: Context): RexyDatabase {
        val db = RexyDatabase.create(app)
        val journal = ListeningSessionJournal(db)
        if (!recovered) {
            journal.recover()
            recovered = true
        }
        pending.drain(journal::write)
        return db
    }

    private fun drainOrRetry(app: Context) {
        try {
            drain(app)
        } catch (error: Exception) {
            if (!retryScheduled) Log.e(TAG, "Could not persist listening sessions; will retry", error)
            scheduleRetry(app)
        }
    }

    private fun scheduleRetry(app: Context) {
        if (retryScheduled) return
        retryScheduled = true
        worker.schedule({
            retryScheduled = false
            drainOrRetry(app)
        }, RETRY_MS, TimeUnit.MILLISECONDS)
    }
}

internal class PendingListeningWrites {
    private val entries = linkedMapOf<String, ListeningCheckpoint>()

    fun add(checkpoint: ListeningCheckpoint) {
        if (entries[checkpoint.sessionId]?.completed == null) {
            entries[checkpoint.sessionId] = checkpoint
        }
    }

    fun drain(write: (ListeningCheckpoint) -> Unit) {
        val queue = entries.values.iterator()
        while (queue.hasNext()) {
            write(queue.next())
            queue.remove()
        }
    }
}
